# Скрипты сбора данных ЭПОС

Консольные скрипты для проверки и отладки интеграции с ЭПОС.Школа (`edu-epos.permkrai.ru`) без приложения.
Тот же набор запросов потом используется в Android-приложении.

## Требования

- Node.js 20+ (проверено на 24)
- Установленные Edge или Chrome (для входа через ЕСИА)

## Установка

```powershell
npm install
```

## Вход (один раз, потом по мере истечения сессии)

```powershell
npm run epos:login
```

Откроется окно браузера с `epos.permkrai.ru`. Войдите через ЕСИА (пароль и коды — только в окне браузера).
Скрипт сам нажмёт «Вход через ЕСИА» и «Электронный журнал и дневник», дождётся cookie сессии и закроет окно.
Cookie сохраняются в `scripts/epos/.auth/cookies.json` (в git не попадают).

Сессия ЭПОС — сессионная (живёт, пока жив браузерный профиль `.profile/`), поэтому при истечении просто запустите `epos:login` ещё раз:
пока жива сессия ЕСИА, вход пройдёт в один клик, без SMS.

## Синхронизация

```powershell
npm run epos:sync
# или с параметрами:
node scripts/epos/sync.mjs --from 2026-12-28 --to 2027-01-10 --out scripts/epos/out
```

Результат:
- `scripts/epos/out/epos-data.json` — нормализованный снимок: `days["YYYY-MM-DD"] = { lessons, homeworks, marks, ec }`
- `scripts/epos/out/raw/*.json` — сырые ответы API (только с `--no-raw` не сохраняются)

## Тесты (без сети)

```powershell
npm run epos:test
```

## Что внутри

| Файл | Назначение |
|---|---|
| `lib/client.mjs` | `EposClient`: запросы к API, автоопределение id (профиль, учебный год, класс, группы) |
| `lib/normalize.mjs` | превращение сырых ответов в снимок по дням |
| `lib/cookies.mjs` | разбор/сборка cookie |
| `login.mjs` | вход через ЕСИА в браузере (Playwright) |
| `sync.mjs` | CLI-синхронизация |

## Эндпоинты (подробнее — в `research/epos-api.md`)

- `GET /jersey/api/schedule_items` — расписание уроков (`from`, `to`, `group_id`, `cancelled`, `with_*`)
- `GET /core/api/student_homeworks` — домашнее задание (`begin_date`, `end_date` в `DD.MM.YYYY`)
- `GET /core/api/marks` — оценки (`created_at_from`, `created_at_to`)
- `GET /core/api/subjects`, `/core/api/final_marks`, `/reports/api/progress/json`
- `GET /ec/api/ec_groups`, `/ec/api/ec_schedule_items` — внеурочная деятельность

Авторизация: cookie `auth_token`, `profile_id` (+ заголовки `auth-token`, `profile-id`), браузерный `User-Agent` и `Referer`.
