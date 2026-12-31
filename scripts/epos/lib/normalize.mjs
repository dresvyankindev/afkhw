// Normalize raw EPOS API responses into a compact { days: { 'YYYY-MM-DD': {...} } } snapshot.

const pad2 = (n) => String(n).padStart(2, '0');

/** [2026, 12, 30] -> '2026-12-30' */
export function ymdFromArray(arr) {
  if (!Array.isArray(arr) || arr.length < 3) return null;
  return `${arr[0]}-${pad2(arr[1])}-${pad2(arr[2])}`;
}

/** '30.12.2026' -> '2026-12-30' */
export function ymdFromDmy(s) {
  const m = /^(\d{2})\.(\d{2})\.(\d{4})/.exec(String(s || ''));
  return m ? `${m[3]}-${m[2]}-${m[1]}` : null;
}

/** [13, 30, 0] -> '13:30' */
export function fmtTime(arr) {
  if (!Array.isArray(arr) || arr.length < 2) return null;
  return `${pad2(arr[0])}:${pad2(arr[1])}`;
}

/** [13, 30, 0] + 40 min -> '14:10' */
export function addMinutes(arr, minutes) {
  if (!Array.isArray(arr) || arr.length < 2) return null;
  const total = arr[0] * 60 + arr[1] + (Number(minutes) || 0);
  return `${pad2(Math.floor(total / 60) % 24)}:${pad2(total % 60)}`;
}

function cleanHomeworkText(description) {
  const text = String(description ?? '').replace(/\s+/g, ' ').trim();
  if (!text || text.toLowerCase() === 'не задано') return '';
  return text;
}

/**
 * @param {object} input
 * @param {Array} input.schedule     raw /jersey/api/schedule_items
 * @param {Array} input.homeworks    raw /core/api/student_homeworks
 * @param {Array} input.marks        raw /core/api/marks
 * @param {Array} input.subjects     raw /core/api/subjects
 * @param {Array} [input.ecSchedule] raw /ec/api/ec_schedule_items
 */
export function buildSnapshot({ schedule = [], homeworks = [], marks = [], subjects = [], ecSchedule = [], from, to }) {
  const subjectById = new Map((Array.isArray(subjects) ? subjects : []).map((s) => [s?.id, s?.name]));
  const days = {};
  const day = (key) => (days[key] ??= { date: key, lessons: [], homeworks: [], marks: [], ec: [] });

  for (const s of Array.isArray(schedule) ? schedule : []) {
    const key = ymdFromArray(s?.date);
    if (!key) continue;
    const duration = Number(s?.duration) || 0;
    day(key).lessons.push({
      id: s.id ?? null,
      number: s.study_ordinal ?? null,
      start: fmtTime(s.time),
      end: addMinutes(s.time, duration),
      duration: duration || null,
      subject: s.subject_name ?? '',
      group: s.group_name ?? '',
      room: s.room_name ?? '',
      teacherId: s.teacher_id ?? null,
      topic: s.lesson_name ?? s.topic_name ?? '',
      cancelled: !!s.cancelled,
      replaced: !!s.replaced,
      transferred: !!(s.is_transferred || s.transferred_to_date || s.transferred_from_date),
      comment: s.comment ?? null,
    });
  }

  for (const h of Array.isArray(homeworks) ? homeworks : []) {
    const hw = h?.homework_entry?.homework ?? {};
    const key = ymdFromDmy(hw.date_prepared_for);
    if (!key) continue;
    const text = cleanHomeworkText(h?.homework_entry?.description);
    day(key).homeworks.push({
      id: h.id ?? null,
      subjectId: hw.subject_id ?? null,
      subject: hw.subject?.name ?? subjectById.get(hw.subject_id) ?? '',
      text,
      assignedOn: hw.date_assigned_on ?? null,
      required: !!hw.is_required,
      ready: !!h.is_ready,
      classWork: !!hw.is_class_room_job,
      attachments:
        (Array.isArray(h?.homework_entry?.attachments) ? h.homework_entry.attachments.length : 0) +
        (Array.isArray(h?.attachments) ? h.attachments.length : 0),
    });
  }

  for (const m of Array.isArray(marks) ? marks : []) {
    const key = ymdFromDmy(m?.date);
    if (!key) continue;
    day(key).marks.push({
      id: m.id ?? null,
      subjectId: m.subject_id ?? null,
      subject: subjectById.get(m.subject_id) ?? '',
      value: m.name ?? '',
      weight: m.weight ?? null,
      controlForm: m.control_form_name ?? null,
      exam: !!m.is_exam,
      date: m.date ?? null,
    });
  }

  for (const e of Array.isArray(ecSchedule) ? ecSchedule : []) {
    const key = typeof e?.date === 'string' ? e.date.slice(0, 10) : ymdFromArray(e?.date);
    if (!key) continue;
    day(key).ec.push({
      id: e.id ?? null,
      title: e.ec_course_calendar_lesson_name ?? '',
      start: e.begin_time ?? null,
      end: e.end_time ?? null,
      ordinal: e.ordinal ?? null,
      roomId: e.room_id ?? null,
    });
  }

  for (const d of Object.values(days)) {
    d.lessons.sort((a, b) => String(a.start || '').localeCompare(String(b.start || '')) || (a.number ?? 0) - (b.number ?? 0));
    d.homeworks.sort((a, b) => String(a.subject).localeCompare(String(b.subject), 'ru'));
    d.marks.sort((a, b) => String(a.date || '').localeCompare(String(b.date || '')));
    d.ec.sort((a, b) => String(a.start || '').localeCompare(String(b.start || '')));
  }

  return {
    fetchedAt: new Date().toISOString(),
    from: from ?? null,
    to: to ?? null,
    days: Object.fromEntries(Object.entries(days).sort(([a], [b]) => a.localeCompare(b))),
  };
}
