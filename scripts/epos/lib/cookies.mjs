// Helpers for EPOS cookie headers.

/** "a=1; b=2=3" -> { a: '1', b: '2=3' } */
export function parseCookieHeader(header) {
  const out = {};
  for (const part of String(header || '').split(';')) {
    const i = part.indexOf('=');
    if (i === -1) continue;
    const k = part.slice(0, i).trim();
    const v = part.slice(i + 1).trim();
    if (k) out[k] = v;
  }
  return out;
}

/** { a: '1', b: '2' } -> "a=1; b=2" */
export function buildCookieHeader(map) {
  return Object.entries(map)
    .filter(([k]) => k)
    .map(([k, v]) => `${k}=${v}`)
    .join('; ');
}
