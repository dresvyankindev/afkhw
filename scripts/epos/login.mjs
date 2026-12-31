#!/usr/bin/env node
// Opens a real browser window (Edge/Chrome via Playwright, persistent profile in .profile/),
// walks through ESIA login with minimal clicks, waits until the edu-epos session cookies appear,
// and saves the cookie header to .auth/cookies.json.
import { chromium } from 'playwright-core';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const profileDir = path.join(here, '.profile');
const authDir = path.join(here, '.auth');
const authFile = path.join(authDir, 'cookies.json');

const START_URL = process.env.EPOS_URL || 'https://epos.permkrai.ru/';
const EDU_ORIGIN = 'https://edu-epos.permkrai.ru';
const TIMEOUT_MS = Number(process.env.EPOS_LOGIN_TIMEOUT_MS || 10 * 60 * 1000);

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

async function launchBrowser() {
  fs.mkdirSync(profileDir, { recursive: true });
  const opts = { headless: false, viewport: null, args: ['--start-maximized'], locale: 'ru-RU' };
  for (const channel of [process.env.EPOS_BROWSER, 'msedge', 'chrome'].filter(Boolean)) {
    try {
      const ctx = await chromium.launchPersistentContext(profileDir, { ...opts, channel });
      console.log(`[login] браузер: ${channel}`);
      return ctx;
    } catch (e) {
      console.log(`[login] ${channel} не запустился: ${String(e.message).split('\n')[0]}`);
    }
  }
  throw new Error('Не удалось запустить Edge или Chrome');
}

async function tryClick(page, text) {
  try {
    const el = page.locator(`text=${text}`).first();
    if ((await el.count()) > 0 && (await el.isVisible())) {
      await el.click({ timeout: 2000 });
      return true;
    }
  } catch {
    /* ignore */
  }
  return false;
}

async function main() {
  const ctx = await launchBrowser();
  const page = ctx.pages()[0] ?? (await ctx.newPage());
  await page.goto(START_URL, { waitUntil: 'domcontentloaded', timeout: 45000 }).catch(() => {});
  console.log('[login] Открылось окно браузера. Войдите через ЕСИА (пароль и коды вводятся только в окне).');
  console.log('[login] Жду появления сессии ЭПОС... (окно закроется само)');

  const deadline = Date.now() + TIMEOUT_MS;
  let lastClick = 0;
  let saved = null;

  while (Date.now() < deadline) {
    await sleep(1500);

    // Auto-click helpers: "Вход через ЕСИА" on Keycloak page and "Электронный журнал и дневник" on /systems.
    if (Date.now() - lastClick > 7000) {
      for (const p of ctx.pages()) {
        let url = '';
        try {
          url = p.url();
        } catch {
          continue;
        }
        if (/auth-epos\.permkrai\.ru/.test(url) && !/\/systems/.test(url)) {
          if (await tryClick(p, 'Вход через ЕСИА')) {
            lastClick = Date.now();
            console.log('[login] нажал «Вход через ЕСИА»');
          }
        } else if (/auth-epos\.permkrai\.ru\/systems/.test(url)) {
          if (await tryClick(p, 'Электронный журнал и дневник')) {
            lastClick = Date.now();
            console.log('[login] открываю «Электронный журнал и дневник»');
          }
        }
      }
    }

    const cookies = await ctx.cookies(EDU_ORIGIN).catch(() => []);
    const map = Object.fromEntries(cookies.map((c) => [c.name, c.value]));
    if (map.auth_token && map.profile_id) {
      saved = {
        savedAt: new Date().toISOString(),
        baseUrl: EDU_ORIGIN,
        cookieHeader: cookies.map((c) => `${c.name}=${c.value}`).join('; '),
        profileId: Number(map.profile_id) || null,
        userId: Number(map.user_id) || null,
      };
      break;
    }
  }

  await ctx.close().catch(() => {});

  if (!saved) {
    console.error('[login] Время ожидания истекло, вход не выполнен.');
    process.exit(1);
  }
  fs.mkdirSync(authDir, { recursive: true });
  fs.writeFileSync(authFile, JSON.stringify(saved, null, 2), { mode: 0o600 });
  console.log(`[login] Готово: сессия сохранена (profile_id=${saved.profileId}) -> ${path.relative(process.cwd(), authFile)}`);
}

main().catch((e) => {
  console.error('[login] ошибка:', e.message);
  process.exit(1);
});
