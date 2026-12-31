# ЭПОС.Школа — разведка API (29.12.2026)

Всё ниже получено на живом аккаунте (учащийся, школа 1713, 2026/2027, `academic_year_id=14`).

## 1. Авторизация

Цепочка входа:
`epos.permkrai.ru` → ЕСИА (`esia.gosuslugi.ru`) → Keycloak `https://auth-epos.permkrai.ru/kk/auth/realms/epos`
(OIDC + PKCE, клиенты `auth` и `ezd`) → `https://edu-epos.permkrai.ru/authenticate/oauth` → cookies на `edu-epos.permkrai.ru`.

Cookie после входа (все — session-only, без Expires):
`auth_token` (32 hex), `profile_id`, `user_id`, `auth_token_by_context`, `long_token`, `hck_auth_token`,
`JSESSIONID`, `USESSION`, `is_auth`, `profile_roles`, `aid`, `from_sudir`, `profile_id_by_context`,
`is_auth_by_context`, плюс `waf_cookie`, `SERVERID`.

Что важно:
- Сессия приложения (`edu-epos`) живёт только пока открыт браузер: все её cookie — сессионные.
  После перезапуска браузера приложение отдаёт 401 и уходит на Keycloak.
- Keycloak SSO (`KEYCLOAK_SESSION`, `KEYCLOAK_IDENTITY`) живёт ~10 ч. Пока он жив и жива сессия ЕСИА
  (`ESIA_SESSION`), повторный вход — один клик «Вход через ЕСИА» без SMS/OTP.
- Полный вход с OTP нужен, когда истекает сессия ЕСИА.
- API-запросы SPA шлёт с cookie и заголовками `auth-token: <auth_token>`, `profile-id: <profile_id>`
  (значения совпадают с cookie), `Accept: application/json`, `Referer` страницы.
  Из Node запрос с cookie + User-Agent + Referer тоже проходит.
- Без cookie — 401. При неполных query-параметрах — 400 `{"code":9,"message":"Параметры поиска не были переданы","type":"validation_error"}`.
- На сайте есть WAF (`waf_cookie`), запросы должны быть похожи на браузерные.

Идентификаторы (пример, из этого аккаунта): `student_profile_id` = `pid` = 18275196, `user_id` = 15192799,
`school_id` = 1713, `academic_year_id` = 14, `class_unit_id` = 453757 (10а),
`group_id` — список из 23 групп ученика (берётся из запроса расписания).

## 2. Эндпоинты (база: https://edu-epos.permkrai.ru)

### Расписание уроков
`GET /jersey/api/schedule_items?from=YYYY-MM-DD&to=YYYY-MM-DD&academic_year_id=14&student_profile_id=...&with_group_class_subject_info=true&with_rooms_info=true&with_course_calendar_info=true&with_lesson_info=true&with_column=true&cancelled=false&group_id=<23 id>&pid=...`

Ответ — массив уроков:
- `date` `[2026,12,28]`, `time` `[13,30,0]`, `duration` 40 (мин)
- `study_ordinal` — номер урока в дне (1..N), `lesson_number` — порядковый номер звонка с переменами (урок 7 → 13)
- `subject_name`, `group_name` (подгруппа/профиль), `room_name`, `teacher_id`
- `lesson_name` / `topic_name` (тема урока), `lesson_type`
- `cancelled`, `replaced`, `is_transferred`, `transferring_id`, `transferred_to_date`, `transferred_from_date`
- `homeworks_to_give`, `homeworks_to_verify` (кол-во), `comment`

Наблюдения (29.12.2026):
- Текущая неделя 28.12–03.01: 18 уроков на 28.12 (6), 29.12 (5), 30.12 (7).
- Прошлые недели (07.12, 14.12, 21.12): по 36 уроков, пн–сб.
- Недели с 04.01.2027 и далее: 0 уроков (ещё не опубликованы / каникулы).
- Флаги `cancelled/replaced/is_transferred` сейчас везде `false`; `cancelled=false|true` в запросе на текущей неделе дал одинаковый результат — как реально приходят отмены, надо проверить в учебный день.

### Звонки (режим пребывания)
- `GET /core/api/bells_timetable_assignments?academic_year_id=14&class_unit_ids=453757&pid=...` → `[{bells_timetable_id: 125625, begin_date, end_date}]`
- `GET /core/api/bells_timetables?ids=125625&include=bells_day_timetables&academic_year_id=14&pid=...` →
  `{id, name, lesson_duration: 45, bells_day_timetables: [{week_day_id, week_day_name, bells: [{ordinal, study_ordinal, is_lesson, bell_types: [{type: "Урок"|"Перемена"}], begin_time, end_time}]}]}`

### Домашнее задание
`GET /core/api/student_homeworks?subject_id=&begin_date=DD.MM.YYYY&end_date=DD.MM.YYYY&page=1&per_page=1000&academic_year_id=14&student_profile_id=...&pid=...`

Массив, элемент:
- `id`, `homework_entry_id`, `is_ready`, `comment`, `teacher_comment`, `attachments`, `remote_attachments`
- `homework_entry`: `description`, `duration`, `no_duration`, `attachments`, `homework: {id, teacher_id, subject_id, is_required, mark_required, group_id, date_assigned_on, date_prepared_for, subject: {id, name}, is_class_room_job}`

`date_prepared_for` — дата урока, к которому задано. Пустое ДЗ приходит как `description: "не задано "`.
За 28–30.12: 14 записей (30.12 — 6, 28.12 — 5, 29.12 — 3), из них 9 с содержательным описанием.

### Оценки
`GET /core/api/marks?student_profile_id=...&created_at_from=DD.MM.YYYY&created_at_to=DD.MM.YYYY&page=1&per_page=200&pid=...`
→ `[{id, name, weight, date, subject_id, teacher_id, control_form_id, grade_system_type: "five", is_exam, is_point, values: [{...}], schedule_lesson_id, group_id, comment}]`
(за декабрь — 35 записей).

### Итоговые оценки
`GET /core/api/final_marks?academic_year_ids=14&page=1&per_page=50&student_profile_id=...&pid=...`
→ `[{value, subject_id, attestation_period_id, is_year_mark, attested, academic_debt, no_mark, ...}]`

### Сводка успеваемости («Все оценки»)
`GET /reports/api/progress/json?academic_year_id=14&student_profile_id=...&hide_half_years=true&pid=...`
→ `[{subject_name, periods: [{name: "1 полугодие", marks: [{values: [{five, hundred, original}], weight, date, control_form_name, topic_name, ...}]}], avg_five, avg_hundred, avg_original}]` (19 предметов).

### Внеурочная деятельность (EC)
- `GET /ec/api/ec_groups?student_ids=...&class_unit_ids=453757&pid=...` → `[{id: 301010, name: "Группа Разговоры о важном 10 \"А\" 1", ec_activity_id, teacher_ids}]`
- `GET /ec/api/ec_schedule_items?academic_year_id=14&begin_date=YYYY-MM-DD&end_date=...&class_unit_ids=453757&ec_group_ids=301010&student...` → `[{date, begin_time, end_time, ordinal, ec_course_calendar_lesson_name, room_id, ...}]`
- `GET /ec/api/ec_activity?class_unit_ids=453757&pid=...`

### Справочники
`/core/api/subjects`, `/core/api/teacher_profiles?ids=...`, `/core/api/rooms?ids=...`, `/core/api/buildings`,
`/jersey/api/groups?group_ids=...`, `/core/api/class_units?ids=...`, `/core/api/student_profiles/{id}`,
`/core/api/academic_years`, `/core/api/control_forms?ids=...`

### Прочее
- `/lms/api/sessions/user_by_context` — проверка сессии (401, если не авторизован)
- `/organizer/api/events?month=12&year=2026&pid=...&school_id=1713` — календарь событий
- `/core/api/news_items`, `/acl/api/users?ids=...`, `/notification/api/notifications/status`
- `/core/api/aware_journals?student_profile_ids=...&week_from=...&week_to=...` — на этом аккаунте всегда `[]`

## 3. Маршруты SPA
`/desktop`, `/student_diary/student_diary/{pid}`, `/student_diary/homeworks`, `/manage/student_schedule`,
`/progress/all_marks`, `/progress/final_marks`, `/progress/dynamic`, `/student_diary/digests`,
`/refs/student_timetables`, `/cabinet`.

## 4. Выводы для приложения

1. **Вход**: WebView на `epos.permkrai.ru` → ЕСИА → после возврата на `edu-epos.permkrai.ru` забрать cookie
   (`auth_token`, `profile_id`, `user_id`, `JSESSIONID`, ...). Хранить в Keystore.
2. **Сессия короткая (session-cookie)**: после перезапуска приложения/WebView, скорее всего, понадобится
   повторный вход; проверить, сохраняются ли в WebView `ESIA_SESSION` и `KEYCLOAK_SESSION` между запусками
   (тогда повторный вход — один клик, без SMS).
3. **Запросы**: GET с cookie + `auth-token`, `profile-id`, браузерным User-Agent и Referer.
   При 401 — перелогин. При 400 `validation_error` — проверить полноту `with_*` и `group_id`.
4. **Расписание** есть на текущую и прошлые недели; на будущее — только после публикации школой.
   Нужен статус «расписание на дату ещё не опубликовано».
5. **ДЗ** привязано к уроку через `date_prepared_for` и `subject_id`/`group_id` — джойн с расписанием по дате и предмету.
6. **Отмены/замены**: поля `cancelled`, `replaced`, `is_transferred`, `transferred_to_date` есть;
   проверить заполнение в реальный учебный день.
7. **Внеурочка** — отдельный API `/ec/...` (то, что в MAX-расписании называют «внеурочкой вместо химии»).

Сырые примеры ответов (с персональными данными) после разбора удалены.
