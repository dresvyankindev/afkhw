import test from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import { EposClient, EposError, pickAcademicYear } from '../lib/client.mjs';
import { parseCookieHeader } from '../lib/cookies.mjs';
import { buildSnapshot, ymdFromArray, ymdFromDmy, fmtTime, addMinutes } from '../lib/normalize.mjs';

function startServer(handler) {
  return new Promise((resolve) => {
    const srv = http.createServer(handler);
    srv.listen(0, '127.0.0.1', () => resolve({ srv, url: `http://127.0.0.1:${srv.address().port}` }));
  });
}

const json = (res, status, body) => {
  res.writeHead(status, { 'Content-Type': 'application/json' });
  res.end(JSON.stringify(body));
};

test('parseCookieHeader parses pairs and keeps "=" inside values', () => {
  assert.deepEqual(parseCookieHeader('auth_token=abc; profile_id=42; x=a=b'), {
    auth_token: 'abc',
    profile_id: '42',
    x: 'a=b',
  });
});

test('normalize helpers', () => {
  assert.equal(ymdFromArray([2026, 12, 30]), '2026-12-30');
  assert.equal(ymdFromDmy('30.12.2026'), '2026-12-30');
  assert.equal(ymdFromDmy('bad'), null);
  assert.equal(fmtTime([8, 5, 0]), '08:05');
  assert.equal(addMinutes([13, 30, 0], 40), '14:10');
  assert.equal(addMinutes([23, 50, 0], 30), '00:20');
});

test('pickAcademicYear prefers the year matching the current school year', () => {
  const years = [
    { id: 13, name: '2025 - 2026' },
    { id: 14, name: '2026 - 2027' },
  ];
  assert.equal(pickAcademicYear(years, new Date(2026, 11, 29)).id, 14);
  assert.equal(pickAcademicYear(years, new Date(2026, 2, 1)).id, 13);
});

test('client sends cookie and auth headers and returns JSON', async () => {
  let seen = null;
  const { srv, url } = await startServer((req, res) => {
    seen = { url: req.url, headers: req.headers };
    json(res, 200, { ok: true });
  });
  try {
    const client = new EposClient({ baseUrl: url, cookieHeader: 'auth_token=tok; profile_id=777; user_id=888' });
    const out = await client.request('/core/api/ping', { a: 1, b: 'x y' });
    assert.deepEqual(out, { ok: true });
    assert.equal(seen.headers.cookie, 'auth_token=tok; profile_id=777; user_id=888');
    assert.equal(seen.headers['auth-token'], 'tok');
    assert.equal(seen.headers['profile-id'], '777');
    assert.match(seen.url, /\/core\/api\/ping\?a=1&b=x\+y/);
  } finally {
    srv.close();
  }
});

test('401 becomes an auth error', async () => {
  const { srv, url } = await startServer((req, res) => json(res, 401, { message: 'unauthorized' }));
  try {
    const client = new EposClient({ baseUrl: url, cookieHeader: 'auth_token=t; profile_id=1' });
    await assert.rejects(client.request('/x'), (e) => e instanceof EposError && e.kind === 'auth' && e.status === 401);
  } finally {
    srv.close();
  }
});

test('400 validation error keeps the server message', async () => {
  const { srv, url } = await startServer((req, res) =>
    json(res, 400, { code: 9, message: 'Параметры поиска не были переданы', type: 'validation_error' })
  );
  try {
    const client = new EposClient({ baseUrl: url, cookieHeader: 'auth_token=t; profile_id=1' });
    await assert.rejects(client.request('/x'), (e) => e instanceof EposError && e.kind === 'validation_error' && /Параметры поиска/.test(e.message));
  } finally {
    srv.close();
  }
});

test('discover() finds academic year, class unit and group ids', async () => {
  const { srv, url } = await startServer((req, res) => {
    const u = new URL(req.url, 'http://x');
    if (u.pathname === '/core/api/academic_years') return json(res, 200, [{ id: 13, name: '2025 - 2026' }, { id: 14, name: '2026 - 2027' }]);
    if (u.pathname === '/core/api/student_profiles/555') {
      return json(res, 200, { id: 555, class_unit_id: 453757, groups: [{ id: 11, subject_id: 1, name: 'A' }, { id: 12, subject_id: 2, name: 'B' }, { id: 11, subject_id: 1, name: 'A' }] });
    }
    json(res, 404, { message: 'not found' });
  });
  try {
    const client = new EposClient({ baseUrl: url, cookieHeader: 'auth_token=t; profile_id=555; user_id=999' });
    const ids = await client.discover();
    assert.equal(ids.profileId, 555);
    assert.equal(ids.userId, 999);
    assert.equal(ids.classUnitId, 453757);
    assert.equal(ids.groupIds.length, 2);
    assert.ok(ids.groupIds.includes(11) && ids.groupIds.includes(12));
  } finally {
    srv.close();
  }
});

test('schedule() sends the full SPA query (group_id, flags, cancelled)', async () => {
  let schedUrl = null;
  const { srv, url } = await startServer((req, res) => {
    const u = new URL(req.url, 'http://x');
    if (u.pathname === '/core/api/academic_years') return json(res, 200, [{ id: 14, name: '2026 - 2027' }]);
    if (u.pathname === '/core/api/student_profiles/555') return json(res, 200, { class_unit_id: 1, groups: [{ id: 21, subject_id: 1 }, { id: 22, subject_id: 2 }] });
    if (u.pathname === '/jersey/api/schedule_items') {
      schedUrl = u;
      return json(res, 200, []);
    }
    json(res, 404, {});
  });
  try {
    const client = new EposClient({ baseUrl: url, cookieHeader: 'auth_token=t; profile_id=555' });
    await client.schedule('2026-12-28', '2027-01-03');
    assert.ok(schedUrl);
    assert.equal(schedUrl.searchParams.get('from'), '2026-12-28');
    assert.equal(schedUrl.searchParams.get('to'), '2027-01-03');
    assert.equal(schedUrl.searchParams.get('group_id'), '21,22');
    assert.equal(schedUrl.searchParams.get('cancelled'), 'false');
    assert.equal(schedUrl.searchParams.get('with_rooms_info'), 'true');
    assert.equal(schedUrl.searchParams.get('student_profile_id'), '555');
  } finally {
    srv.close();
  }
});

test('buildSnapshot normalizes lessons, homework, marks and ec', () => {
  const snapshot = buildSnapshot({
    schedule: [
      { id: 1, date: [2026, 12, 30], time: [8, 30, 0], duration: 40, study_ordinal: 1, subject_name: 'Химия', group_name: 'Химия', room_name: '201', teacher_id: 5, lesson_name: 'Тема', cancelled: false, replaced: false, is_transferred: false },
      { id: 2, date: [2026, 12, 30], time: [9, 20, 0], duration: 40, study_ordinal: 2, subject_name: 'Физика', room_name: '202', cancelled: true },
    ],
    homeworks: [
      { id: 10, is_ready: false, homework_entry: { description: 'Задача 1', attachments: [], homework: { subject_id: 117, subject: { name: 'Химия' }, date_assigned_on: '29.12.2026', date_prepared_for: '30.12.2026', is_required: true, is_class_room_job: false } } },
      { id: 11, is_ready: true, homework_entry: { description: 'не задано ', homework: { subject_id: 118, subject: { name: 'Физика' }, date_prepared_for: '30.12.2026', is_required: false } } },
    ],
    marks: [{ id: 20, date: '30.12.2026', subject_id: 117, name: '4', weight: 2 }],
    subjects: [{ id: 117, name: 'Химия' }],
    ecSchedule: [{ id: 30, date: '2026-12-30', begin_time: '15:00', end_time: '15:40', ordinal: 1, ec_course_calendar_lesson_name: 'Разговоры о важном' }],
    from: '2026-12-28',
    to: '2027-01-03',
  });
  const d = snapshot.days['2026-12-30'];
  assert.ok(d);
  assert.equal(d.lessons.length, 2);
  assert.equal(d.lessons[0].start, '08:30');
  assert.equal(d.lessons[0].end, '09:10');
  assert.equal(d.lessons[0].number, 1);
  assert.equal(d.lessons[1].cancelled, true);
  assert.equal(d.homeworks.length, 2);
  assert.equal(d.homeworks.find((h) => h.id === 10).text, 'Задача 1');
  assert.equal(d.homeworks.find((h) => h.id === 11).text, '');
  assert.equal(d.marks.length, 1);
  assert.equal(d.marks[0].subject, 'Химия');
  assert.equal(d.marks[0].value, '4');
  assert.equal(d.ec.length, 1);
  assert.equal(d.ec[0].title, 'Разговоры о важном');
});
