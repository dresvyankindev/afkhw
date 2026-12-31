// EPOS (edu-epos.permkrai.ru) API client. Auth = cookies + auth-token / profile-id headers.
import { parseCookieHeader } from './cookies.mjs';

export class EposError extends Error {
  constructor(message, { status = 0, kind = 'error', body = null } = {}) {
    super(message);
    this.name = 'EposError';
    this.status = status;
    this.kind = kind; // 'auth' | 'validation_error' | 'http' | ...
    this.body = body;
  }
}

export const DEFAULT_BASE_URL = 'https://edu-epos.permkrai.ru';
export const DEFAULT_USER_AGENT =
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/159.0.0.0 Safari/537.36 Edg/159.0.0.0';

const pad2 = (n) => String(n).padStart(2, '0');

/** Date -> "DD.MM.YYYY" */
export function formatDmy(date) {
  const d = date instanceof Date ? date : new Date(date);
  return `${pad2(d.getDate())}.${pad2(d.getMonth() + 1)}.${d.getFullYear()}`;
}

/** Date -> "YYYY-MM-DD" */
export function formatYmd(date) {
  const d = date instanceof Date ? date : new Date(date);
  return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}`;
}

function toInt(v) {
  const n = Number.parseInt(String(v ?? ''), 10);
  return Number.isFinite(n) ? n : null;
}

function parseAnyDate(v) {
  if (v === null || v === undefined) return null;
  if (typeof v === 'number') return new Date(v > 1e12 ? v : v * 1000);
  const s = String(v).trim();
  let m = /^(\d{2})\.(\d{2})\.(\d{4})/.exec(s);
  if (m) return new Date(Number(m[3]), Number(m[2]) - 1, Number(m[1]));
  m = /^(\d{4})-(\d{2})-(\d{2})/.exec(s);
  if (m) return new Date(Number(m[1]), Number(m[2]) - 1, Number(m[3]));
  return null;
}

/** Pick the current academic year from /core/api/academic_years. */
export function pickAcademicYear(years, now = new Date()) {
  if (!Array.isArray(years) || years.length === 0) return null;
  const flagged = years.find((y) => y && (y.is_current === true || y.current === true));
  if (flagged) return flagged;
  const y1 = now.getMonth() + 1 >= 8 ? now.getFullYear() : now.getFullYear() - 1;
  const byName = years.find(
    (y) => typeof y?.name === 'string' && y.name.includes(String(y1)) && y.name.includes(String(y1 + 1))
  );
  if (byName) return byName;
  const inRange = years.find((y) => {
    const b = parseAnyDate(y?.begin_date ?? y?.date_begin ?? y?.start_date ?? y?.date_from);
    const e = parseAnyDate(y?.end_date ?? y?.date_end ?? y?.date_to);
    return b && e && now >= b && now <= e;
  });
  if (inRange) return inRange;
  return years[years.length - 1];
}

/** Depth-first search: first numeric value found under one of the given keys. */
export function findNumber(obj, keys, depth = 0) {
  if (!obj || typeof obj !== 'object' || depth > 8) return null;
  if (Array.isArray(obj)) {
    for (const item of obj) {
      const r = findNumber(item, keys, depth + 1);
      if (r !== null) return r;
    }
    return null;
  }
  for (const key of keys) {
    const v = obj[key];
    if (typeof v === 'number' && Number.isFinite(v)) return v;
    if (typeof v === 'string' && /^\d+$/.test(v)) return Number(v);
  }
  for (const v of Object.values(obj)) {
    if (v && typeof v === 'object') {
      const r = findNumber(v, keys, depth + 1);
      if (r !== null) return r;
    }
  }
  return null;
}

/** Collect subject-group ids (the `groups` array of a student profile). */
export function collectGroupIds(profile, depth = 0) {
  const ids = [];
  if (!profile || typeof profile !== 'object' || depth > 8) return ids;
  if (Array.isArray(profile)) {
    for (const item of profile) ids.push(...collectGroupIds(item, depth + 1));
    return ids;
  }
  for (const [key, value] of Object.entries(profile)) {
    if ((key === 'groups' || key === 'student_groups') && Array.isArray(value)) {
      for (const g of value) {
        if (g && typeof g === 'object' && typeof g.id === 'number' && (g.subject_id != null || g.subject_name != null || g.name != null)) {
          ids.push(g.id);
        }
      }
    } else if (value && typeof value === 'object') {
      ids.push(...collectGroupIds(value, depth + 1));
    }
  }
  return ids;
}

export class EposClient {
  constructor({ baseUrl = DEFAULT_BASE_URL, cookieHeader, userAgent = DEFAULT_USER_AGENT, fetchImpl = globalThis.fetch } = {}) {
    if (!cookieHeader) throw new Error('EposClient: нужен cookieHeader (запустите login.mjs)');
    this.baseUrl = String(baseUrl).replace(/\/+$/, '');
    this.cookieHeader = cookieHeader;
    this.userAgent = userAgent;
    this.fetchImpl = fetchImpl;
    this.cookies = parseCookieHeader(cookieHeader);
    this.profileId = toInt(this.cookies.profile_id) ?? toInt(this.cookies.user_id);
    this.userId = toInt(this.cookies.user_id);
    this.authToken = this.cookies.auth_token || null;
    this._ids = null;
  }

  async request(path, query = {}) {
    const url = new URL(this.baseUrl + path);
    for (const [k, v] of Object.entries(query)) {
      if (v === undefined || v === null) continue;
      url.searchParams.set(k, String(v));
    }
    const headers = {
      Accept: 'application/json, text/plain, */*',
      'User-Agent': this.userAgent,
      Referer: `${this.baseUrl}/desktop`,
      Cookie: this.cookieHeader,
    };
    if (this.authToken) headers['auth-token'] = this.authToken;
    if (this.profileId) headers['profile-id'] = String(this.profileId);

    const res = await this.fetchImpl(url, { headers });
    const text = await res.text();
    let json = null;
    try {
      json = text ? JSON.parse(text) : null;
    } catch {
      /* not JSON */
    }
    if (res.status === 401) {
      throw new EposError('Сессия ЭПОС истекла. Запустите: npm run epos:login', { status: 401, kind: 'auth', body: text });
    }
    if (!res.ok) {
      const msg = json && typeof json === 'object' && json.message ? json.message : text.slice(0, 200);
      throw new EposError(`ЭПОС вернул ${res.status}: ${msg}`, {
        status: res.status,
        kind: (json && typeof json === 'object' && json.type) || 'http',
        body: json ?? text,
      });
    }
    return json;
  }

  /** Discover ids: profile, academic year, class unit, group ids. */
  async discover() {
    if (this._ids) return this._ids;
    const pid = this.profileId;
    if (!pid) throw new EposError('В cookie нет profile_id — перелогиньтесь', { kind: 'auth' });

    const years = await this.request('/core/api/academic_years', { pid });
    const year = pickAcademicYear(Array.isArray(years) ? years : []);
    const academicYearId = year?.id ?? null;

    let profile = null;
    try {
      profile = await this.request(`/core/api/student_profiles/${pid}`, {
        academic_year_id: academicYearId,
        with_groups: 'true',
        with_archived_groups: 'true',
        pid,
      });
    } catch (e) {
      if (e instanceof EposError && e.kind === 'auth') throw e;
    }

    let groupIds = collectGroupIds(profile);
    let classUnitId = findNumber(profile, ['class_unit_id']);

    if (groupIds.length === 0) {
      try {
        const list = await this.request('/core/api/student_profiles', {
          user_profile_id: pid,
          academic_year_id: academicYearId,
          with_groups: 'true',
          with_archived_groups: 'true',
          by_user: 'true',
          with_ae_group_periods: 'true',
          pid,
        });
        for (const p of Array.isArray(list) ? list : [list]) {
          groupIds.push(...collectGroupIds(p));
          if (classUnitId == null) classUnitId = findNumber(p, ['class_unit_id']);
        }
      } catch (e) {
        if (e instanceof EposError && e.kind === 'auth') throw e;
      }
    }

    this._ids = {
      profileId: pid,
      userId: this.userId,
      academicYearId,
      classUnitId,
      groupIds: [...new Set(groupIds)],
    };
    return this._ids;
  }

  async schedule(from, to, { cancelled = false } = {}) {
    const ids = await this.discover();
    const query = {
      from: formatYmd(from),
      to: formatYmd(to),
      academic_year_id: ids.academicYearId,
      student_profile_id: ids.profileId,
      with_group_class_subject_info: 'true',
      with_rooms_info: 'true',
      with_course_calendar_info: 'true',
      with_lesson_info: 'true',
      with_column: 'true',
      cancelled: String(cancelled),
      pid: ids.profileId,
    };
    if (ids.groupIds.length) query.group_id = ids.groupIds.join(',');
    return this.request('/jersey/api/schedule_items', query);
  }

  async homeworks(from, to) {
    const ids = await this.discover();
    return this.request('/core/api/student_homeworks', {
      subject_id: '',
      begin_date: formatDmy(from),
      end_date: formatDmy(to),
      page: 1,
      per_page: 1000,
      academic_year_id: ids.academicYearId,
      student_profile_id: ids.profileId,
      pid: ids.profileId,
    });
  }

  async marks(from, to) {
    const ids = await this.discover();
    return this.request('/core/api/marks', {
      student_profile_id: ids.profileId,
      created_at_from: formatDmy(from),
      created_at_to: formatDmy(to),
      page: 1,
      per_page: 200,
      pid: ids.profileId,
    });
  }

  async subjects() {
    const ids = await this.discover();
    return this.request('/core/api/subjects', { student_profile_id: ids.profileId, pid: ids.profileId });
  }

  async finalMarks() {
    const ids = await this.discover();
    return this.request('/core/api/final_marks', {
      academic_year_ids: ids.academicYearId,
      page: 1,
      per_page: 50,
      pid: ids.profileId,
      student_profile_id: ids.profileId,
    });
  }

  async progress() {
    const ids = await this.discover();
    return this.request('/reports/api/progress/json', {
      academic_year_id: ids.academicYearId,
      hide_half_years: 'true',
      pid: ids.profileId,
      student_profile_id: ids.profileId,
    });
  }

  async ecGroups() {
    const ids = await this.discover();
    if (ids.classUnitId == null) return [];
    return this.request('/ec/api/ec_groups', {
      student_ids: ids.profileId,
      class_unit_ids: ids.classUnitId,
      pid: ids.profileId,
    });
  }

  async ecSchedule(from, to, ecGroupIds = []) {
    const ids = await this.discover();
    if (ids.classUnitId == null || ecGroupIds.length === 0) return [];
    return this.request('/ec/api/ec_schedule_items', {
      academic_year_id: ids.academicYearId,
      begin_date: formatYmd(from),
      end_date: formatYmd(to),
      class_unit_ids: ids.classUnitId,
      ec_group_ids: ecGroupIds.join(','),
      student_ids: ids.profileId,
      pid: ids.profileId,
    });
  }
}
