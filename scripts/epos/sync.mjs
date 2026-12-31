#!/usr/bin/env node
// Fetches EPOS data (schedule, homework, marks, bells, extracurricular) and saves a normalized snapshot.
// Usage: node scripts/epos/sync.mjs [--from YYYY-MM-DD] [--to YYYY-MM-DD] [--out DIR] [--no-raw]
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { EposClient, EposError } from './lib/client.mjs';
import { buildSnapshot, ymdFromArray } from './lib/normalize.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const authFile = path.join(here, '.auth', 'cookies.json');

const USAGE = `Синхронизация ЭПОС.
  node scripts/epos/sync.mjs [--from YYYY-MM-DD] [--to YYYY-MM-DD] [--out DIR] [--no-raw]
По умолчанию: со вчера до +7 дней, вывод в scripts/epos/out/.
Перед первым запуском: npm run epos:login`;

function parseArgs(argv) {
  const args = { out: path.join(here, 'out'), from: null, to: null, raw: true, help: false };
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (a === '--from') args.from = argv[++i];
    else if (a === '--to') args.to = argv[++i];
    else if (a === '--out') args.out = argv[++i];
    else if (a === '--no-raw') args.raw = false;
    else if (a === '--help' || a === '-h') args.help = true;
  }
  return args;
}

function parseYmdArg(s, fallback) {
  if (!s) return fallback;
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(s);
  if (!m) throw new Error(`Дата должна быть в формате YYYY-MM-DD: ${s}`);
  return new Date(Number(m[1]), Number(m[2]) - 1, Number(m[3]));
}

async function main() {
  const args = parseArgs(process.argv.slice(2));
  if (args.help) {
    console.log(USAGE);
    return;
  }
  if (!fs.existsSync(authFile)) {
    console.error('Нет сохранённой сессии. Сначала выполните: npm run epos:login');
    process.exit(2);
  }

  const auth = JSON.parse(fs.readFileSync(authFile, 'utf8'));
  const today = new Date();
  today.setHours(0, 0, 0, 0);
  const from = parseYmdArg(args.from, new Date(today.getTime() - 24 * 3600 * 1000));
  const to = parseYmdArg(args.to, new Date(today.getTime() + 7 * 24 * 3600 * 1000));

  const client = new EposClient({ baseUrl: auth.baseUrl, cookieHeader: auth.cookieHeader });
  const ids = await client.discover();
  console.log(
    `[sync] profile=${ids.profileId} user=${ids.userId} year=${ids.academicYearId} classUnit=${ids.classUnitId} groups=${ids.groupIds.length}`
  );

  const [schedule, homeworks, marks, subjects] = await Promise.all([
    client.schedule(from, to),
    client.homeworks(from, to),
    client.marks(from, to),
    client.subjects().catch(() => []),
  ]);

  let ecGroups = [];
  let ecSchedule = [];
  try {
    ecGroups = (await client.ecGroups()) || [];
    if (ecGroups.length) ecSchedule = (await client.ecSchedule(from, to, ecGroups.map((g) => g.id))) || [];
  } catch (e) {
    if (e instanceof EposError && e.kind === 'auth') throw e;
    console.warn('[sync] внеурочка недоступна:', e.message);
  }

  let finalMarks = [];
  let progress = [];
  try {
    finalMarks = (await client.finalMarks()) || [];
  } catch (e) {
    if (e instanceof EposError && e.kind === 'auth') throw e;
  }
  try {
    progress = (await client.progress()) || [];
  } catch (e) {
    if (e instanceof EposError && e.kind === 'auth') throw e;
  }

  const fromStr = ymdFromArray([from.getFullYear(), from.getMonth() + 1, from.getDate()]);
  const toStr = ymdFromArray([to.getFullYear(), to.getMonth() + 1, to.getDate()]);

  const snapshot = buildSnapshot({
    schedule: schedule || [],
    homeworks: homeworks || [],
    marks: marks || [],
    subjects: subjects || [],
    ecSchedule: ecSchedule || [],
    from: fromStr,
    to: toStr,
  });
  snapshot.student = {
    profileId: ids.profileId,
    userId: ids.userId,
    academicYearId: ids.academicYearId,
    classUnitId: ids.classUnitId,
  };
  snapshot.ecGroups = ecGroups;
  snapshot.finalMarks = finalMarks;
  snapshot.progress = progress;

  fs.mkdirSync(args.out, { recursive: true });
  if (args.raw) {
    const rawDir = path.join(args.out, 'raw');
    fs.mkdirSync(rawDir, { recursive: true });
    fs.writeFileSync(path.join(rawDir, 'schedule.json'), JSON.stringify(schedule, null, 1));
    fs.writeFileSync(path.join(rawDir, 'homeworks.json'), JSON.stringify(homeworks, null, 1));
    fs.writeFileSync(path.join(rawDir, 'marks.json'), JSON.stringify(marks, null, 1));
    fs.writeFileSync(path.join(rawDir, 'subjects.json'), JSON.stringify(subjects, null, 1));
    fs.writeFileSync(path.join(rawDir, 'ec_groups.json'), JSON.stringify(ecGroups, null, 1));
    fs.writeFileSync(path.join(rawDir, 'ec_schedule.json'), JSON.stringify(ecSchedule, null, 1));
    fs.writeFileSync(path.join(rawDir, 'final_marks.json'), JSON.stringify(finalMarks, null, 1));
    fs.writeFileSync(path.join(rawDir, 'progress.json'), JSON.stringify(progress, null, 1));
  }

  const outFile = path.join(args.out, 'epos-data.json');
  fs.writeFileSync(outFile, JSON.stringify(snapshot, null, 1));

  const days = Object.values(snapshot.days);
  const totalLessons = days.reduce((n, d) => n + d.lessons.length, 0);
  const totalHw = days.reduce((n, d) => n + d.homeworks.length, 0);
  const totalMarks = days.reduce((n, d) => n + d.marks.length, 0);
  console.log(`[sync] ${fromStr}..${toStr}: дней ${days.length}, уроков ${totalLessons}, ДЗ ${totalHw}, оценок ${totalMarks}`);
  for (const d of days) {
    console.log(
      `  ${d.date}: уроков ${d.lessons.length}, ДЗ ${d.homeworks.length}, оценок ${d.marks.length}${d.ec.length ? `, внеурочка ${d.ec.length}` : ''}`
    );
  }
  console.log(`[sync] сохранено: ${path.relative(process.cwd(), outFile)}`);
}

main().catch((e) => {
  if (e instanceof EposError && e.kind === 'auth') {
    console.error(e.message);
    process.exit(2);
  }
  console.error('[sync] ошибка:', e.message);
  if (e?.body) console.error(typeof e.body === 'string' ? e.body.slice(0, 300) : JSON.stringify(e.body).slice(0, 300));
  process.exit(1);
});
