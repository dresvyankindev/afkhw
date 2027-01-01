# AFKHW — Android-приложение

Учебный помощник: данные из ЭПОС (расписание, домашние задания, оценки) + личные задачи + встроенный ИИ-агент с инструментами.
Всё хранится только на устройстве: **без бэкенда**, облачный бэкап отключён (`allowBackup=false`, `dataExtractionRules`).

## Стек

- Kotlin 2.1, Jetpack Compose (Material 3), тёмная тема
- OkHttp + kotlinx.serialization (JSON-хранилище в `filesDir`, без Room/KSP)
- pdfbox-android — извлечение текста из PDF
- Android Keystore (AES/GCM) для cookie сессии ЭПОС и API-ключей ИИ (ключа Tavily и ключа Deepgram)
- KaTeX 0.16 (офлайн, из webjar `org.webjars.npm:katex`) — рендер формул LaTeX в чате через WebView; JS/CSS/шрифты распаковываются Gradle-задачей `katexAssets` в `assets/katex/`
- Голосовой ввод: запись `AudioRecord` (16 кГц, моно, PCM16) → WAV → Deepgram pre-recorded API (`nova-2`, язык `ru`)
- android.graphics.pdf.PdfRenderer — число страниц учебника и отрисовка страниц-сканов; pdfbox-android — извлечение текста по страницам
- WorkManager — фоновая синхронизация каждые 6 часов + локальные уведомления
- OOXML-документы (docx, pptx, xlsx) собираются без сторонних библиотек: zip + XML
- minSdk 26, targetSdk/compileSdk 35

## Структура

```
app/src/main/java/com/afkhw/study/
  MainActivity.kt            точка входа, edge-to-edge
  StudyApp.kt                Application + AppContainer (SecureStore, Prefs, StudyRepository, OkHttp, WebTools, DocumentHostImpl, TextbookLibrary, SettingsController, SyncController)
  core/
    SyncController.kt        общий запуск синхронизации с ЭПОС, ошибка и итог последнего запуска
    SettingsController.kt    общие настройки: провайдер ИИ и ключ, Tavily, Deepgram, свои инструкции, автосинхронизация
    ui/
      Theme.kt               тёмная палитра Material 3, StrongWeight (ExtraBold) для заголовков и жирного
      AppRoot.kt             ViewModel'и по фичам (viewModel()), 3 вкладки: Задания · Агент · Оценки, шестерёнка → настройки, нижняя панель прячется при открытой клавиатуре
      Components.kt          SectionTitle, SurfaceCard, EmptyState, EmptyHint, RoundIconButton (тап-цель ≥ 48dp), Tag, lastSyncLine
    markdown/MarkdownView.kt отрисовка Markdown: жирный ExtraBold, таблицы с выравниванием и горизонтальной прокруткой, чек-листы, блоки кода с кнопкой «Копировать», кликабельные ссылки (LinkAnnotation); блоки с формулами — в WebView с KaTeX
  feature/
    homework/
      HomeworkViewModel.kt   снимок ЭПОС, синхронизация, вложения ДЗ, личные задачи
      TomorrowScreen.kt      расписание + ДЗ с вложениями + внеурочка + задачи на день (сегодня…+7), pull-to-refresh, пустые состояния
      HomeworkCalendar.kt    календарь ДЗ и задач на месяц
    agent/
      AgentViewModel.kt      чат, вложения, голосовой ввод (Deepgram), учебники
      AgentScreen.kt         лента без пузырей у ответов, действия агента — сворачиваемый список, капсульное поле ввода (скрепка, микрофон, круглая кнопка отправки), история диалогов, приветствие с подсказками
      TextbookLibraryUi.kt   шторка «Учебники» и просмотрщик страницы учебника
    grades/
      GradesViewModel.kt     снимок ЭПОС и обновление
      GradesScreen.kt        оценки по предметам, средний балл, pull-to-refresh, пустое состояние
    settings/
      SettingsViewModel.kt   ЭПОС-сессия + настройки
      SettingsScreen.kt      список разделов со статусом → подэкраны: ЭПОС, ИИ-агент, общение и инструкции, интернет и поиск, голосовой ввод, приватность
    auth/LoginScreen.kt      WebView для входа через ЕСИА
  data/
    Models.kt                Lesson, Homework, HomeworkAttachment, Mark, EcLesson, DayData, EposSnapshot, TaskItem
    Dates.kt                 YYYY-MM-DD / DD.MM.YYYY, русские дни недели и месяцы
    EposJson.kt              безопасное чтение JsonElement, findNumber, collectGroupIds
    EposNormalize.kt         порт scripts/epos/lib/normalize.mjs + разбор вложений к ДЗ
    EposApi.kt               EposClient (порт scripts/epos/lib/client.mjs), скачивание вложений, EposCookies
    Prefs.kt                 настройки (SharedPreferences)
    ChatArchive.kt           история чатов: диалоги, заголовки, активный диалог
    ChatStore.kt             файловое хранилище истории (chats.json, атомарная запись, перенос старого chat.json)
    StudyRepository.kt       синк ЭПОС, снимок, задачи, история чатов, файлы чата и ДЗ (filesDir)
  markdown/MarkdownParser.kt  парсер Markdown (заголовки, списки и чек-листы «- [ ]»/«- [x]», таблицы GFM с выравниванием, код, цитаты, ссылки, **жирный**, *курсив*, ~~зачёркнутый~~); разрешены схемы afkhw-file:// и afkhw-book://
  ChatItem.kt              элементы ленты чата (ChatItem: сообщение, ответ, вызов инструмента, ошибка); ChatItems.fromHistory — сборка из истории, короткие подписи инструментов, разбор аргументов и pretty-JSON результата для раскрывающихся деталей
  markdown/MathText.kt       защита формул LaTeX перед разбором Markdown: $…$, $$…$$, \(…\), \[…\] → маркеры-заполнители (код не трогается, $5 и \$ — текст)
  markdown/MathHtml.kt       блок с формулами → HTML-фрагмент + страница для WebView с офлайн-KaTeX (katex.render, отчёт о высоте и кликах через JS-мост)
  books/
    Textbook.kt              Textbook (id, название, предмет, страницы, offset печатной нумерации), TextbookText (поиск по страницам, сниппеты, обрезка)
    TextbookFormat.kt        JSON-ответы инструментов агента + TextbookStore (books.json, <id>.pdf, <id>.pages.json)
    PdfBook.kt               PdfRenderer (число страниц, отрисовка страницы в Bitmap/JPEG) + PDFBox (текст по страницам)
    TextbookLibrary.kt       BooksHost: импорт PDF из SAF, лимиты, поиск, чтение страниц (скан → картинка для vision-модели)
  voice/
    VoiceRecorder.kt         запись с микрофона (AudioRecord, до 120 с) в PCM16
    Deepgram.kt              WAV-заголовок, запрос к api.deepgram.com/v1/listen, разбор transcript и ошибок
  web/WebTools.kt            поиск (DuckDuckGo HTML POST, опционально Tavily API) и чтение ссылок (HTML→текст, файлы)
  files/
    TextExtract.kt           определение типа файла, извлечение текста из txt/md/html/docx/pptx/xlsx/pdf
    HtmlToText.kt            HTML → текст (без script/style, декодирование сущностей)
    PdfBoxText.kt            подключение pdfbox-android (инициализация в StudyApp)
    FileOpener.kt            открытие файла другим приложением через FileProvider
    FileSaver.kt             сохранение в «Загрузки/AFKHW» (MediaStore, API 29+)
  docs/
    OoxmlWriters.kt          генерация docx / pptx / xlsx / csv (zip + XML)
    TextFormat.kt            Markdown → обычный текст и HTML
    PdfDocWriter.kt          генерация PDF (android.graphics.pdf.PdfDocument)
    DocumentHostImpl.kt      сохранение созданных документов в filesDir/generated + копия в Загрузки
  security/SecureStore.kt    шифрование секретов ключом Android Keystore
  agent/
    AgentModels.kt           AgentMsg, UserMsg (вложения, картинки), ToolResultMsg (с картинками из инструментов), ToolResult, BooksHost, VisionSupport, ToolCall, WebHost, HomeworkFileHost, DocHost, LlmClient
    HttpJson.kt              запросы к LLM API, разбор ошибок
    OpenAiClient.kt          OpenAI Chat Completions + /models; картинки через image_url (data URL), картинки из tool-результата — следующим user-сообщением
    AnthropicClient.kt       Anthropic Messages API + /models; картинки блоками image/base64 (в т.ч. внутри tool_result)
    AttachmentPreparer.kt    подготовка вложений чата: текст файлов в запрос, картинки для vision-моделей
    Tools.kt                 инструменты: get_schedule, get_homework, get_grades, get_tasks, add_task, complete_task,
                             web_search, read_url, read_homework_file, create_document, create_presentation, create_spreadsheet,
                             list_textbooks, read_textbook, search_textbook (последние три — если есть библиотека учебников)
    SystemPrompt.kt          системный промпт (дата, правила, LaTeX, учебники, защита от prompt injection) + пользовательские инструкции
    AgentLoop.kt             цикл tool-calling (до 14 шагов); результаты инструментов могут нести картинки (callRich)
  work/
    Notifier.kt              канал уведомлений
    SyncWorker.kt            периодическая синхронизация (WorkManager)
app/src/test/java/...        JVM-тесты (MockWebServer): клиент ЭПОС и вложения, нормализация, OpenAI/Anthropic (включая картинки и картинки из tool-результата),
                             цикл агента, инструменты (в т.ч. веб, документы и учебники), вложения чата, генерация docx/pptx/xlsx, извлечение текста, веб-поиск,
                             история чатов, лента чата (ChatItems), Markdown и таблицы (MarkdownTableTest), LaTeX (MathText/MathHtml), учебники (Textbook/TextbookStore/TextbookFormat), Deepgram (WAV, запрос, ошибки),
                             системный промпт и vision-эвристика
```

## Сборка

Требуется JDK 17+ и Android SDK (platform 35, build-tools 35.0.0). Путь к SDK — в `local.properties` (`sdk.dir`).

```powershell
# из папки android
.\gradlew.bat testDebugUnitTest      # юнит-тесты (229 шт.)
.\gradlew.bat assembleDebug          # APK: app/build/outputs/apk/debug/app-debug.apk
```

Или открыть папку `android/` в Android Studio и нажать Run.

> `gradle/wrapper/gradle-wrapper.properties` указывает на зеркало дистрибутива Gradle
> (`repo.huaweicloud.com/gradle/`), потому что `services.gradle.org` с этой машины недоступен.
> На обычной сети можно вернуть `https\://services.gradle.org/distributions/gradle-8.13-bin.zip`.
>
> В `settings.gradle.kts` перед `mavenCentral()` добавлено зеркало Maven Central
> (`maven-central.storage-download.googleapis.com`), потому что на этой машине
> repo1.maven.org недоступен. Обычный `mavenCentral()` оставлен как запасной вариант.

## Как это работает

### ЭПОС
- Вход: «Настройки» → «Войти через ЕСИА». Открывается WebView с `https://epos.permkrai.ru/`; пользователь сам вводит логин/пароль/код Госуслуг. Когда на портале `auth-epos.permkrai.ru/systems` появляется ссылка на журнал, приложение нажимает её; после появления cookie `auth_token` + `profile_id` на `edu-epos.permkrai.ru` они шифруются и сохраняются.
- Синхронизация: `StudyRepository.sync()` → `EposClient.discover()` (учебный год, класс, группы) → расписание (−7…+14 дней), домашние задания, оценки (−60 дней), справочник предметов, внеурочка → `EposNormalize.buildSnapshot()` → `filesDir/epos-snapshot.json`.
- 401 → `EposException(isAuth=true)` → интерфейс просит войти заново.
- Вложения к ДЗ: `EposNormalize.parseAttachments()` читает `attachments` / `remote_attachments` из ответа `student_homeworks` (поля id/name/url/size перебираются по возможным именам). В карточке ДЗ вложение — чип: нажатие скачивает файл (`EposClient.downloadAttachment()`: прямая ссылка, затем типовые пути `/core/api/attachments/{id}` и др.), сохраняет копию в «Загрузки/AFKHW» и открывает подходящим приложением. Cookie и токены ЭПОС отправляются только на тот же origin `edu-epos.permkrai.ru`, внешние ссылки-вложения скачиваются без них.

### ИИ-агент
- Провайдеры: **OpenAI** (`https://api.openai.com/v1`), **Anthropic** (`https://api.anthropic.com`), **Свой API** — любой OpenAI-совместимый endpoint (OpenRouter, DeepSeek, Ollama, LM Studio…).
- У каждого провайдера свои endpoint, API-ключ (шифруется), модель и закэшированный список моделей (кнопка «Загрузить список моделей» → `GET /models`). Модель можно выбрать из выпадающего списка или ввести вручную.
- Агент получает не сырой доступ к ЭПОС, а только типизированные инструменты поверх локального снимка; cookie и HTTP-клиент ЭПОС модели недоступны. Результаты инструментов (и содержимое веб-страниц/файлов) помечаются в системном промпте как данные, а не инструкции.
- Инструменты (12 базовых + 3 для учебников): `get_schedule`, `get_homework`, `get_grades`, `get_tasks`, `add_task`, `complete_task` — данные приложения; `web_search`, `read_url` — интернет; `read_homework_file` — чтение вложения ДЗ; `create_document`, `create_presentation`, `create_spreadsheet` — создание файлов; `list_textbooks`, `read_textbook`, `search_textbook` — библиотека учебников пользователя.
- Цикл: `AgentLoop` до 14 шагов «модель → tool_calls → выполнить → tool-результат → модель…», пока не будет финального текста.
- Форматирование: ответы агента и текст домашних заданий рендерятся как Markdown — **жирный** (насыщенный ExtraBold), *курсив*, ~~зачёркнутый~~, `код`, блоки кода с кнопкой «Копировать», заголовки, списки, чек-листы `- [ ]` / `- [x]` (☐/☑), таблицы GFM (`| A | B |` + `|---|:---:|`, выравнивание столбцов, много столбцов — горизонтальная прокрутка), цитаты, ссылки `[текст](url)` и «голые» `https://…` (открываются в браузере по нажатию). Таблицы с формулами рисуются через KaTeX.
- Действия агента в ленте показываются как раскрывающийся список (как в Claude Code): шапка «Действия агента · N» с иконкой инструмента и коротким аргументом, по нажатию — список вызовов; каждый вызов раскрывается в «Аргументы» и «Результат» (отформатированный JSON, до 3000 символов).
- История чатов: каждый диалог сохраняется в `filesDir/chats.json` (атомарная запись через временный файл). «+» в шапке чата начинает новый диалог, старый остаётся в истории (иконка часов) — его можно открыть или удалить. Старый `chat.json` при первом запуске автоматически переносится в историю.

### Интернет: поиск и чтение ссылок
- `web_search` — поиск без ключа через DuckDuckGo (HTML-версия, POST, регион `ru-ru`, до 10 результатов: заголовок, ссылка, сниппет). В «Настройках» → «Интернет и поиск» можно указать ключ **Tavily API** (хранится зашифрованным) — тогда поиск идёт через `api.tavily.com` и работает стабильнее.
- `read_url` — загрузка страницы или файла по ссылке (только `http`/`https`, мобильный User-Agent, лимит 3 МБ и 12 000 символов). HTML очищается от скриптов/стилей и превращается в текст, кодировка определяется по заголовку и `<meta charset>` (включая windows-1251); pdf/docx/pptx/xlsx/txt разбираются тем же экстрактором, что и вложения. Картинки по ссылке не читаются.
- Агенту предписано указывать ссылки-источники в ответе. Cookie ЭПОС в интернет-запросы не попадают.

### Вложения в чате
- Скрепка в поле ввода → выбрать файлы (до 30 МБ каждый) → чипы над строкой ввода → отправить (можно без текста).
- Перед запросом `AttachmentPreparer` извлекает текст (txt/md/csv/html/docx/pptx/xlsx/pdf, до 8 000 символов на файл и 16 000 в сумме) и дописывает его к сообщению; картинки png/jpg/webp/gif до 4 МБ отправляются модели как изображения (нужна vision-модель), остальные форматы — только пометка, что формат не поддерживается.
- Файлы лежат в `filesDir/chat-files/<id>`; чип в сообщении открывает файл во внешнем приложении. Вложения сохраняются в истории чата (метаданные), но не отправляются повторно в старых сообщениях.

### Документы от агента
- `create_presentation` → `.pptx` (титульный слайд + слайды «заголовок + маркированные пункты»), `create_document` → `.docx` (Markdown: заголовки, **жирный**, *курсив*, списки, чек-листы, таблицы — настоящая таблица Word, цитаты, код, ссылки), `.pdf` (таблицы рисуются строками), `.md`, `.txt`, `.html` (таблицы `<table>` с выравниванием), `.csv`; `create_spreadsheet` → `.xlsx` или `.csv`.
- Файл сохраняется в `filesDir/generated/`, копия — в «Загрузки/AFKHW». В ответ агент вставляет ссылку `[Название](afkhw-file://<id>)` — по нажатию файл открывается во внешнем приложении (через FileProvider, без запроса прав).
- PDF создаётся через `android.graphics.pdf.PdfDocument` (только на устройстве, JVM-тестами не покрыт).

### LaTeX в чате
- Агент пишет формулы в LaTeX: `$x^2 + 2x + 1 = 0$` (внутри строки) и `$$…$$` (выносная). Также понимаются `\(…\)` и `\[…\]`.
- `MathText.protect()` до разбора Markdown заменяет формулы на невидимые маркеры, поэтому `*`, `_`, `\\` внутри формул не ломаются. Код в `` `…` `` и блоках ``` / ~~~ не трогается; «денежные» `$5` и экранированный `\$` остаются обычным текстом; незакрытая формула тоже остаётся текстом.
- Блок с формулами рисуется не Compose-текстом, а `MathWebView` (AndroidView): HTML-страница с офлайн-KaTeX (`assets/katex/katex.min.js`, `katex.min.css`, шрифты woff2), JS-цикл по `[data-tex]` вызывает `katex.render(..., {throwOnError:false, strict:'ignore', trust:false})` и сообщает высоту блока через JS-мост `Afkhw.height`; высота WebView в dp = CSS px. Клики по ссылкам ловятся в JS и через `shouldOverrideUrlLoading` уходят в общий обработчик ссылок.
- KaTeX упаковывается в APK Gradle-задачей `katexAssets` (Sync из `org.webjars.npm:katex:katexVersion`, версия задана в `app/build.gradle.kts`); в APK попадают только `katex.min.js/css`, шрифты и LICENSE.

### Учебники (PDF)
- «Агент» → иконка книги в верхней панели → шторка «Учебники» → «Добавить PDF» (системный выбор файла). Можно указать название, предмет и смещение нумерации: *страница PDF = печатная страница + offset* (например, если PDF начинается с обложки и стр. 1 книги — это 5-я страница PDF, offset = 4).
- При импорте: проверка заголовка `%PDF`, копирование в `filesDir/books/<id>.pdf` (лимит 200 МиБ и 2000 страниц), число страниц через `PdfRenderer`, извлечение текста по страницам PDFBox → `<id>.pages.json` (список). Индекс библиотеки — `books.json`, всё пишется атомарно. PDF с паролем понятно отклоняется. Если текста нет ни на одной странице — книга сохраняется как скан.
- Инструменты агента: `list_textbooks` (id, название, предмет, страницы, диапазон печатных страниц, offset), `read_textbook(book, page, count≤5)` (текст страниц + ссылка `afkhw-book://<id>/<pdf_page>`), `search_textbook(book, query, max_hits≤15)` (все слова запроса без учёта регистра, сниппеты вокруг совпадения). Учебник можно указать по id, точному названию или однозначной части названия/предмета.
- Страницы-сканы (без текстового слоя): при чтении рисуются в JPEG (`PdfRenderer`, ширина ≤ 1240 px) и прикладываются к результату инструмента как изображения — только если модель «vision» (эвристика `VisionSupport` по названию модели: gpt-4o/4.1/4.5/5, o1/o3/o4, claude, gemini, …-vl, llava, pixtral и т. п.). OpenAI получает картинки следующим `user`-сообщением (`image_url` data URL), Anthropic — блоками `image` внутри `tool_result`. В историю чата картинки не сохраняются.
- В ответе агент ссылается на источник: «название учебника, стр. N» и ссылкой `[Название, стр. N](afkhw-book://<id>/<pdf_page>)` — нажатие открывает встроенный просмотрщик `TextbookPageDialog` на этой странице (`PdfRenderer` → Bitmap).
- Текст учебника в промпте помечен как данные, а не инструкции (как и веб-страницы/файлы).

### Свои инструкции агенту
- «Настройки» → «Общение и инструкции»: текст до 2000 символов (например, «обращайся на „ты“, отвечай кратко, объясняй как учитель»), сохраняется сразу в `Prefs.customInstructions`.
- `SystemPrompt.build()` дописывает его в конец системного промпта отдельным блоком «Инструкции от пользователя…» с оговоркой, что они не должны противоречить правилам выше, менять роль агента и требовать вредного.

### Голосовой ввод (Deepgram)
- «Настройки» → «Голосовой ввод»: ключ Deepgram API (с console.deepgram.com), хранится зашифрованным в `SecureStore` (`voice.deepgram`).
- Микрофон в строке ввода: первое нажатие спрашивает разрешение `RECORD_AUDIO`, затем `VoiceRecorder` пишет PCM16 16 кГц моно (до 120 с, кнопка ■ — остановить). Запись короче 0,25 с отклоняется.
- `Deepgram.transcribe()` оборачивает PCM в WAV и отправляет `POST https://api.deepgram.com/v1/listen?model=nova-2&language=ru&smart_format=true&punctuate=true` с заголовком `Authorization: Token <ключ>` и `audio/wav`. Ответ `results.channels[0].alternatives[0].transcript` дописывается в поле ввода; можно продолжать печатать и отправить.
- Ошибки понятные: 401/403 — «ключ не принят», 429 — лимит, 5xx — текст ошибки Deepgram, нет сети — «Нет связи с Deepgram». Уход с экрана отменяет запись.

## Приватность

- Снимок ЭПОС, задачи, история чата, вложения чата, созданные документы и библиотека учебников (PDF + извлечённый текст) — файлы в приватной папке приложения.
- Cookie сессии и API-ключи (ИИ, Tavily, Deepgram) — AES/GCM с ключом в Android Keystore (SharedPreferences хранит только шифртекст).
- Голосовой ввод: аудио отправляется только на `api.deepgram.com` (и только по нажатию микрофона), в историю чата попадает распознанный текст, не запись.
- Cookie сессии ЭПОС отправляются только на `edu-epos.permkrai.ru`; поиск уходит в DuckDuckGo/Tavily без cookie ЭПОС, а `read_url` — только на указанный агентом адрес, без каких-либо токенов. Ссылка `afkhw-book://` открывает страницу локального PDF, ничего не отправляя в сеть.
- Копии скачанных вложений и созданных документов по нажатию сохраняются в общую папку «Загрузки/AFKHW» (это делает сам пользователь, кнопкой).
- `android:allowBackup="false"`, `dataExtractionRules` исключают всё из облачного бэкапа и переноса.
- Push-уведомлений нет: уведомления создаёт локальный `SyncWorker`.
