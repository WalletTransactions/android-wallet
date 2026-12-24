# Устройство приложения

Классический слоёный Android-проект без DI и без Room: экраны обращаются к
процессному кэшу-синглтону, а весь SQL сосредоточен в четырёх классах слоя данных.

## Слои

```mermaid
flowchart TB
    subgraph UI
        A["Activities<br/>Fragments"]
        B["Adapters<br/>RateChartView"]
    end
    subgraph Domain["Модель в памяти"]
        S["Singleton<br/>кэш справочников"]
        M["AccountList · CurrencyList<br/>CurrencyPairList · IconList<br/>OperationList"]
    end
    subgraph DataLayer["Слой данных"]
        H["WalletDbHelper<br/>схема и миграции"]
        L["WalletDbLoader<br/>чтение"]
        C["WalletDbCRUD<br/>запись"]
        F["WalletFillData<br/>WalletImportData"]
    end
    DB[("SQLite<br/>wallet.db")]

    A --> B
    A --> S
    B --> S
    S --> M
    A --> L
    A --> C
    S --> L
    L --> DB
    C --> DB
    F --> DB
    H --> DB
```

**UI** — `Activities/` и `Adapters/`. Наследуются от `AppCompatActivity`, тема
`AppTheme.NoActionBar` там, где нужен свой `Toolbar`. Единственное кастомное
представление — `Views/RateChartView` (график курса с перетаскиваемым выделением периода).

**Модель в памяти** — коллекции из `DataItems/`. Списки уведомляют подписчиков через
самодельный `onListChanged` (`List<ListChanged>`), без LiveData.

**Слой данных** — `Data/`:

| Класс | Ответственность |
| --- | --- |
| `WalletContract` | Имена таблиц и колонок, единый источник строковых литералов |
| `WalletDbHelper` | `onCreate` / `onUpgrade`, создание таблиц и представлений |
| `WalletDbLoader` | Все запросы на чтение, включая отчётные |
| `WalletDbCRUD` | Вставки, обновления, удаления, чистка битых операций |
| `WalletFillData` | Первичное наполнение справочников |
| `WalletImportData` | Импорт CSV |

## Кэш справочников

`Singleton.instance` — статический объект процесса. Держит долгоживущие
`SQLiteDatabase` (readable и writable) и лениво загружаемые справочники.

```java
Singleton.instance.getIconList(context);        // грузит один раз
Singleton.instance.reloadIconList(context);     // сбрасывает и перечитывает
```

Кэш надо инвалидировать вручную после записи в базу. `IconEditDialog` вызывает
`reloadIconList` после вставки, обновления и удаления, а `IconManagerActivity`
затем пересобирает адаптер целиком — при смене `icon_type` иконка переезжает
в другую группу, и `notifyDataSetChanged` этого не отразит.

`getReadableDatabase`, `getWritableDatabase` и `getDbHelper` — `synchronized`: базу
открывают и главный поток, и фоновые (`DbInitActivity`, воркеры WorkManager), а без
блокировки два потока могли завести по своему `WalletDbHelper`. Helper создаётся на
application context.

### Первое открытие базы — в фоне

`WalletDbHelper.onCreate` (схема + посев из `seed.json`, иконки перекодируются в PNG)
и `onUpgrade` выполняются там, где базу попросили первой. Раньше это был главный поток
в `MainActivity.onCreate` — на Huawei P20 Pro первый запуск ловил ANR (android-wallet#40,
openspec `fix-first-start-anr`). Теперь точки входа — `MainActivity` (иконка),
`AiActivity` и `StatementImportActivity` («Поделиться») — сразу после `super.onCreate`
зовут `DbInit.redirectIfNeeded`:

- база готова, если файл есть и `user_version ≥ DATABASE_VERSION` (заголовок читается
  `SQLiteDatabase.openDatabase(…, OPEN_READONLY)` без helper'а; после первого «да» —
  статический флаг);
- не готова — экран закрывается, открывается `DbInitActivity` «Готовим кошелёк…»:
  поток `db-init` открывает базу через `Singleton` (там и посев, и миграции), затем
  открывается исходный экран с его intent'ом из `DbInit.EXTRA_NEXT`. ClipData и флаги
  `FLAG_GRANT_*_URI_PERMISSION` переносятся на экран подготовки, иначе право на файл из
  «Поделиться» не доехало бы до «Выписки». Ошибка открытия — текст на том же экране.

Новая точка входа (exported activity), которая трогает базу в `onCreate`, должна
звать `DbInit.redirectIfNeeded` так же. Экраны, открытые изнутри приложения, база
уже готова к их запуску. На P20 Pro подготовка на чистой установке — около 30 с,
почти всё время — `Bitmap.compress` иконок посева.

`getCurrencyPairList` ведёт себя иначе: перечитывает базу при **каждом** вызове.
Поэтому `CurrencyPairList.clear()` обязателен внутри загрузчика, иначе список
дублируется. Расхождение с остальными геттерами намеренным не выглядит.

## Тексты и языки

openspec `android-i18n`, spec `ui-language`. Все тексты интерфейса — ресурсы:
`res/values/` — английский (базовый: любой язык телефона, кроме русского),
`res/values-ru/` — русский. Файлы по экранам: `strings.xml` (тексты layout/menu),
`strings_main.xml`, `strings_operation.xml`, `strings_accounts.xml`,
`strings_currency.xml`, `strings_templates.xml`, `strings_settings.xml`,
`strings_import.xml`, `strings_sync.xml`, `strings_ai.xml`. Числа — `<plurals>`.
На Android 13+ язык приложения выбирается в системных настройках
(`res/xml/locales_config.xml`, `android:localeConfig`).

- Экраны берут строки через `getString`. Классы без экрана (журнал синка, отчёт
  импорта, `AiTexts`) — через `Texts`: контекст приложения ставит
  `WalletApplication.onCreate`.
- Не переводятся: логи, технические детали исключений (по-английски), SQL, данные в
  файлах экспорта и строки, уходящие на сервер, — такие литералы с кириллицей помечены
  `// not UI`.
- Системные категории хранятся и синкаются как `Transfer` / `Transfer commission`, а
  показываются `AccountItem.getDisplayName()` на языке интерфейса; `getName()` — для
  правки, поиска по имени и синка.
- `ci/check_hardcoded_text.sh` (GitHub CI и `ci/run_unit_tests.sh`) не пускает кириллицу
  в литералах Java и атрибутах layout/menu; `UiLanguageTest` проверяет, что в `values/`
  и `values-ru/` одни и те же ключи и подстановки.
- Robolectric-тесты идут на русском (`src/test/resources/robolectric.properties`,
  `qualifiers=ru`); английский — явным `@Config(qualifiers = "en")`.

## Общая шапка корневых экранов

Четыре таба нижней панели — «Операции» (`MainActivity`), «Кошельки»
(`AccountActivity`), «Отчёты» (`ReportActivity`), «Ещё» (`MoreActivity`) —
наследуются от `BaseTabActivity`. Экран сам знает только про свой список; всё
остальное в шапке общее и живёт в одном месте.

```
setContentView(...) → свои findViewById → initTabScreen(tabId, title) → reloadSharedAndTabData()
                                                                              │
                                        refreshSummaryCard() + refreshFilterBanner() + reloadTabData()
```

| Что | Где |
| --- | --- |
| Период, фильтр по счетам, валюта эквивалента | `PeriodFilterState` (один объект на процесс) |
| Заголовок, кнопки фильтра и валюты | `view_tab_title.xml` + `view_tab_actions.xml` (оба `<merge>`) |
| Пилюля периода, карточка состояния денег, строка фильтра | `view_period_summary.xml` |
| Нижняя панель и «+» | `view_bottom_nav.xml` + `BottomNav.setActiveTab` |
| Цифры карточки | `BaseTabActivity.refreshSummaryCard()` — одна реализация на все табы |

`PeriodFilterState` дублирует своё состояние в `AppSettings`
(SharedPreferences), поэтому период и фильтр переживают и переход между табами,
и перезапуск приложения. Переходы по панели идут с
`FLAG_ACTIVITY_REORDER_TO_FRONT`: уже открытый таб поднимается, а не создаётся
заново. Чтобы поднятый экран не показывал устаревшее, состояние считает правки
счётчиком `revision`, а `onResume` сравнивает его с тем, что экран отрисовал.

Экраны «вглубь» (операция, фильтр, пикеры, настройки, курсы) панель и шапку не
подключают и наследуются напрямую от `AppCompatActivity`. `AccountActivity` в
режиме пикера (`cAccountSelectedType`) вообще не ставит layout — `initTabScreen`
там не вызывается, и `BaseTabActivity` это учитывает.

Фильтр по счетам доходит только до ленты операций: `LoadOperations` принимает
`DataFilter`, а `GenerateReportGetBalanceToDate` его аргумент игнорирует, и
отчётные запросы дохода/расхода его не принимают вовсе. То есть при активном
фильтре список сужается, а цифры карточки остаются за весь период — так было и
до вынесения шапки в общий блок, но теперь это правится в одном месте.

Смысл фильтра по счетам (`DataFilter.getSQLFilter`): выбранные счета делятся на
кошельки и категории (`AccountItem.isOperatingAccount()`). Внутри группы счета
соединяются через «ИЛИ» (операция проходит, если её сторона — откуда или куда —
входит в группу), группы между собой — через «И». Пустая группа ничего не
ограничивает, поэтому фильтр только по категориям или только по кошелькам работает
как раньше. В `AppSettings` по-прежнему лежит один список id; на группы он
делится при сборке запроса. Тот же `getSQLFilter` использует `WalletDbLoader` и для
ленты, и для отчётов «Доход»/«Расход».

Готовый фильтр одним действием ставит `PeriodFilterState.presetFilter(ctx, ids, kind,
searchText)`: счета, вид и текст берутся из аргументов, суммы сбрасываются. Им
пользуется кнопка фильтра на экране существующего кошелька или категории
(`AccountItemActivity`); после вызова поднимается таб «Операции»
(`FLAG_ACTIVITY_REORDER_TO_FRONT`). Если включена настройка «Все операции по счёту»
(`AppSettings.isAccountFilterAllTime`), кнопка ещё ставит период ленты от первой до
последней операции счёта (`WalletDbLoader.LoadAccountOperationRange` →
`PeriodFilterState.setPeriod`); у счёта без операций период не меняется.
«Найти подобные» на экране операции (`TransactionActivity`) общий фильтр не трогает: оно
открывает `FilterActivity` с предустановкой (`FilterActivity.buildPresetIntent`: счета,
вид, комментарий и сумма «от» = «до» в валюте кошелька, их собирает `SimilarFilter`).
В общее состояние всё уходит только по «Показать N»; тогда `TransactionActivity`
поднимает «Операции». Экран «Фильтр» показывает крестик у каждого заданного параметра;
он очищает только этот параметр в форме.

## Раскладка экранов-справочников

openspec `unified-reference-list-layout` (спека `list-screen-layout`). Пять экранов —
«Курсы валют» (`activity_currencypair_list.xml`, образец), «Список валют»
(`activity_currency_picker.xml`), «Контрагенты», «Долги», «Иконки и категории» — устроены
одинаково, сверху вниз: шапка, блок фильтра, список, нижняя панель добавления.

- **Корень — `RelativeLayout`.** Поиск `layout_below` шапки, прокручиваемая область
  `layout_below` поиска и `layout_above` нижней панели, панель `alignParentBottom`. Так
  список не заезжает под кнопку (в отличие от `FrameLayout` с плавающей кнопкой).
- **Стили** в `values/styles_filter_chip.xml`: `ListSearchField` (поле в `bg_input_pill`,
  40dp) и `ListAddButton` (пунктирная `bg_pill_dashed`, 50dp). Экран подставляет `style=`,
  свои id, подсказку и `onClick`. На «Контрагентах» в панели две кнопки в ряд (`0dp` с весом
  1): «+ Новый» и вторичная «Из контактов» (`bg_pill_secondary`).
- **«Долги» без нижней кнопки**: заём заводится операцией, поэтому у экрана только блок
  фильтра (поиск, чипы направления, чип «Показывать архивные» через `Chips.paint`) вне
  `ScrollView`; итоги и займы прокручиваются под ним.
- **«Иконки и категории»**: поиск фильтрует группы `IconList.filterGroupedByName` — то же
  правило подстроки, что `AccountNames.matchesSearch` (без регистра, «ё» = «е», пробелы по
  краям). При непустом запросе группы раскрыты; пустая выдача — «Ничего не найдено».
- **«Кошельки и категории»** (`AccountPickerActivity` в `mCatalogMode`, openspec
  `catalog-filters-panel`): фильтры справочника лежат в панели «Фильтры» (`catalogFilterPanel`),
  а не отдельными строками. Кнопка (`btnFilters`) стоит в строке поиска справа от поля; поле
  поиска и переключатель «Категории / Кошельки» остаются вне панели и видны всегда, в подписи
  кнопки — число нестандартных условий текущей вкладки (`CatalogFilter.activeCount`; группа —
  одно условие, архив общий). В панели: на «Кошельках» чипы типов (одиночный выбор), на
  «Категориях» чипы вида «Расход / Доход / Оба», общий чип-переключатель «Показывать архивные»
  (как на «Долгах», `Chips.paint`). Правила — в чистом классе `CatalogFilter`: **вид
  сравнивается точно** (мультивыбор, ИЛИ; «Расход» не включает «Оба»; системные категории без
  вида видны только когда ни один вид не выбран). Это не `CategoryKindFilter`: тот отдаёт слоту
  «Статья расхода/дохода» категории своего вида **и «Оба»** и держит уже выбранную; слот
  операции панели не имеет, а `buildRows` справочника `cCategoryKind` не получает. Фильтры
  живут, пока открыт экран, и не сохраняются.
- **Исходное состояние панели** — две настройки приложения (`AppSettings`, оба по умолчанию
  выкл.): `catalogPanelWallets` и `catalogPanelCategories` — `isCatalogPanelOpen(ctx, wallets)`
  / `setCatalogPanelOpen`. В «Настройках» они в разделе «СПРАВОЧНИК» («Панель фильтров:
  Кошельки», «Панель фильтров: Категории»). Экран читает их в `onCreate` в два флага
  (`mWalletsPanelOpen`, `mCategoriesPanelOpen`) — у каждой вкладки своё состояние; тап по
  «Фильтры» меняет только эти поля и **настройку не пишет** (тот же приём, что у
  `isSummaryOtherExpanded`). Настройки только локальные: не синхронизируются и не входят в
  JSON-экспорт.
- `windowSoftInputMode="adjustResize"` у «Контрагентов», «Долгов» и «Иконок» нужен, чтобы
  клавиатура поднимала нижнюю панель, а не перекрывала её.

## Раскладка на широком экране

openspec `tablet-layout`, спека `large-screen-layout`. Планшет в альбоме отличается от
телефона только ресурсами: в коде нет проверок `if (isTablet)`.

- **Порог — `sw480dp`, альбомные отличия — `sw480dp-land`.** Samsung GT-N8000 (1280×800 при
  160 dpi) система описывает как `sw800dp`, в альбоме `w1280dp h728dp`, в портрете
  `w800dp h1208dp`. Порог ниже обычного `sw600dp`, чтобы ловить и 7-дюймовые планшеты.
  Телефоны, на которых проверяем (Huawei P20 Pro, Pixel 8 Pro ≈ 411 dp), ниже порога в любой
  ориентации. Рельса только в альбоме: в портрете планшет остаётся с нижней панелью.
- **Рельса вместо нижней панели.** Корень каждой из четырёх вкладок (`activity_transaction_list`,
  `activity_account`, `activity_report`, `activity_more`) — горизонтальный `LinearLayout`:
  слева `view_nav_rail` («+», Операции, Кошельки, Отчёты, Ещё), справа прежний
  `RelativeLayout` с нижней панелью. Размеры заданы в ресурсах: `nav_rail_width` и
  `bottom_nav_height` равны 0dp и 76dp в `values/dimens.xml`, 88dp и 0dp в
  `values-sw480dp-land/dimens.xml`. Нижняя панель на планшете не убирается из раскладки, она
  сжата до 0: к ней привязано содержимое (`layout_above="@id/bottomNav"`).
- **id и обработчики.** У пунктов рельсы свои id (`railOps`, `railWallets`, `railReport`,
  `railMore`, `railAdd`), чтобы `findViewById` не путал два `include`. Обработчики `onClick`
  те же, что у нижней панели (`navOperations` …, `btnOperationAdd`), поэтому `BaseTabActivity`
  не меняется. `BottomNav.setActiveTab` подсвечивает пару «пункт панели — пункт рельсы» и
  скрывает из доступности ту навигацию, что сжата до нуля: рельсу на телефоне (`GONE`) и
  нижнюю панель на планшете (`INVISIBLE`, чтобы `layout_above` продолжал работать).
- Старые `layout-w900dp` и `values-w820dp` срабатывают по доступной ширине. На N8000 в
  альбоме (`w1280dp`) они включаются, в портрете (`w800dp`) нет.
- **Колонка ограниченной ширины.** `Views/MaxWidthLayout` — `FrameLayout`, который сам занимает
  всю ширину, а содержимое меряет не шире `app:contentMaxWidth` и ставит по центру (атрибут
  не `maxWidth`: это имя уже есть в constraintlayout). Значение — `@dimen/content_max_width`:
  0 (без ограничения) в `values`, 640dp в `values-sw480dp`, то есть на планшете в обеих
  ориентациях. Обёрнуты содержимое «Операций», «Кошельков» и «Ещё» (`contentColumn`, вместе
  с шапкой и карточкой итогов; нижняя панель остаётся на всю ширину) и корень
  `activity_transaction`.
- **«Отчёты» в две колонки.** Тело экрана (сводка + таблицы «Расходы» и «Доходы») вынесено из
  `activity_report` в `content_report_body.xml` с двумя вариантами: `layout/` — таблицы друг
  под другом (телефон и портрет планшета, колонка `content_max_width`), `layout-sw480dp-land/` —
  две колонки в `LinearLayout` с `weightSum=2` и весом 1. Идентификаторы в обоих одни, поэтому
  `ReportActivity` от варианта не зависит. Скрытая секция (`GONE`) оставляет оставшейся ровно
  половину ширины, без отдельной ветки в коде.
- **«Кошельки» сеткой.** Список — обычный `ListView` с заголовками секций строками списка, поэтому
  колонки получаются упаковкой: `Activities/WalletGrid.pack` складывает кошельки по
  `@integer/wallet_columns` (1 в `values`, 2 в `values-sw480dp-land`) в одну строку списка,
  заголовок секции — всегда своя строка. При одной колонке строки и тап прежние (тап ловит
  `ListView`), в сетке строка — горизонтальный контейнер из ячеек равной ширины, лишние ячейки
  невидимы, но держат место, тап ловит каждая ячейка. Колонка «Кошельков» в альбоме шире
  остальных — `@dimen/wallets_max_width` (960dp в `values-sw480dp-land`), иначе две карточки
  выходят по ~300dp.
- **Форма операции — контроллер, два хозяина.** Код формы живёт в `TransactionForm`
  (`ContextWrapper` над экраном-хозяином), а не в `TransactionActivity`. Связь с хозяином — интерфейс
  `TransactionFormHost` (`startForResult` для экранов выбора, `onFormFinished(resultCode, data)` вместо
  прежних `setResult`+`finish`). Раскладку `activity_transaction` раздувают с контроллером как с
  контекстом (`TransactionForm.inflate`), поэтому `android:onClick` находит его публичные методы.
  Хозяев двое: `TransactionActivity` (отдельный экран — телефон, портрет, вызовы из «ИИ»/«Долгов»/
  импорта/шаблонов/«+» с других вкладок) и правая панель «Операций» в `MainActivity`.
- **Состояние формы.** `saveSnapshot()`/`applySnapshot()`: исходные аргументы и набранное поверх.
  `TransactionActivity` кладёт его в `onSaveInstanceState`; `MainActivity` — при открытой панели; при
  пересоздании в портрете панели нет, и снимок уходит в `TransactionActivity` через
  `cRestoreState`. По исходным аргументам форма поднимается заново, поэтому связанные проводки и
  «оригиналы» для «что-то поменялось» берутся из базы, а не из снимка.
- **Двухпанельные «Операции».** `activity_transaction_list.xml`: рядом с лентой `FrameLayout formPane`
  (вес `@dimen/form_pane_weight`: 0 на телефоне, 1,5 в `values-sw480dp-land`; видимость ставит
  `MainActivity` по `@bool/form_two_pane`). Тап по строке и «+» (`BaseTabActivity.launchOperationForm`,
  хук) открывают форму в панели; открытая операция обведена (`TransactionArrayAdapter.selectedTranId`,
  `bg_card_row_selected`); сохранить/удалить/«назад» очищают панель до подсказки и перечитывают ленту.
  `MainActivity` объявлен с `adjustResize` — иначе набор комментария в панели не поднимает окно.
- **Меню операции в ленте (openspec `operation-long-press-menu`).** Долгое нажатие на строку
  «Операций» открывает `OperationMenu` — «Изменить» / «Дублировать» / «Добавить в шаблон» /
  «Удалить»; у займа (подпись или долговой кошелёк у любой стороны, включая вторую ногу) только
  «Изменить» и «Удалить». Лента хранит `OperationItem` с подвешенными `LinkedLeg` и
  `LinkedCommission`, поэтому меню ничего не читает из базы: `OperationDraft.fromItem` разбирает его
  на поля окна (вид — по ноге или по счетам, «Куда» — кошелёк ноги, сумма получателя, комиссия и
  сторона её списания). Тот же разбор используют окно правки (`TransactionForm.loadLinkedParts`),
  дубль (`TransactionActivity.buildDuplicateIntent`: обычные extras новой операции плюс
  `cAmountTo`, `cCommission*`; дата и время — исходные, `cOpUuid` нет) и шаблон
  (`OperationTemplateActivity.buildPrefillIntent(ctx, draft)`; общая сумма — `templateTotal`, как у
  кнопки «Сохранить как шаблон»). Подтверждение и мягкое удаление — в `OperationDeletion`, общем с
  окном правки: после него лента обновляет только эту строку (`updateSingleTransaction`), а при
  открытой в панели той же операции панель закрывается.
- **Форма окном (запасной вариант).** Для формы не из ленты «Операций» `TransactionActivity` объявлена
  с темой `AppTheme.TransactionForm`: на телефоне и в портрете она равна `AppTheme.NoActionBar`, в
  `values-sw480dp-land` — `windowIsFloating` с затемнением. Ширину floating-окно само не знает — её ставит
  `onCreate` из `@dimen/form_window_width` (0 / 640dp) **после** `setContentView` (`PhoneWindow` при
  установке декора сбрасывает floating-окно в `WRAP_CONTENT`).
- Тест: `NavRailLayoutTest` поднимает вкладки в профилях N8000 (`sw800dp`, альбом и
  портрет), нижней границы порога (`sw500dp-land`) и телефона (`sw411dp-land`) и проверяет
  рельсу и ширину колонки; `MaxWidthLayoutTest` — сам контейнер; `TabletColumnsTest` —
  упаковку сетки кошельков, `wallet_columns` по профилям и две колонки «Отчётов»;
  `TransactionFormWindowTest` — окно формы на планшете в альбоме; `TransactionFormStateTest` — клики
  раскладки и состояние формы; `TwoPaneOperationsTest` — панель, подсветка, сохранение, поворот.

## Схема базы

```mermaid
erDiagram
    icon {
        int _id PK
        text name
        blob image
        int icon_type
        int origin "v86, локальная"
    }
    currency {
        int _id PK
        text name
        text iso_code
        int icon_id FK
        text symbol
        int precision
        int show_in_equivalent "v85, синк"
        int is_shared "v85, локальная"
    }
    account {
        int _id PK
        text name
        text comment
        int icon_id FK
        int is_archived
    }
    account_operating {
        int _id PK "= account._id"
        int currency_id FK
    }
    account_asset {
        int _id PK "= account._id, v89"
        int asset_type "1 недвижимость, 2 авто, 3 прочее"
        int include_in_net_worth
        text comment
    }
    account_debt {
        int _id PK "= account._id, v91"
        text counterparty_uuid FK
        text comment
        text due_date "yyyy-MM-dd или null"
    }
    counterparty {
        int _id PK "v91"
        text name
        text comment
        text icon_uuid
        int is_archived
    }
    counterparty_contact {
        text counterparty_uuid PK "v91, локальная"
        text lookup_key
    }
    operation {
        int _id PK
        text date
        int acc_fr_id FK
        int acc_to_id FK
        real amount
        text comment
    }
    currency_pair {
        int _id PK
        text symbol
        int base_currency_id FK
        int quote_currency_id FK
        int precision
        int is_shared "v85, локальная"
    }
    currency_pair_rate {
        int _id PK
        int currency_pair_id FK
        text date
        real rate
    }
    currency_conversion {
        int _id PK
        int from_currency_id FK
        int to_currency_id FK
        int num
        int currency_pair_id FK
        int is_reverse
    }

    icon ||--o{ account : ""
    icon ||--o{ currency : ""
    account ||--o| account_operating : "расширяет"
    account_operating ||--o| account_asset : "актив"
    account_operating ||--o| account_debt : "заём"
    counterparty ||--o{ account_debt : "uuid"
    counterparty ||--o| counterparty_contact : "uuid"
    account ||--o{ operation : "acc_fr_id / acc_to_id"
    currency ||--o{ account_operating : ""
    currency ||--o{ currency_pair : "base / quote"
    currency_pair ||--o{ currency_pair_rate : ""
    currency_pair ||--o{ currency_conversion : ""
```

### Свои и общие валюты и пары (v85)

На сервере у `currency` и `currency_pair` есть общие строки (`ledger_id IS NULL`,
приходят в pull потоком `reference`) и свои (`ledger_id` леджера, поток `ledger`).
Сервер молча пропускает push чужой строки, поэтому телефон должен их различать:

- `is_shared` (`currency`, `currency_pair`) — только локальная колонка, в push не
  уходит. `SyncEngine.applyCurrency`/`applyCurrencyPair` пишут `1`, если в строке
  pull `ledger_id` пуст, иначе `0`. Строки, созданные на телефоне, — `0`. Общая пара
  не удаляется (`WalletDbCRUD.DeleteCurrencyPair` возвращает 0), форма общей валюты
  только для чтения (`CurrencyFormActivity`, `UpdateCurrency` с `is_shared = 0`).
- `show_in_equivalent` (`currency`, по умолчанию 1) — синкается как
  `currency.show_in_equivalent` (boolean). Push шлёт его всегда; pull без ключа
  (старый сервер) локальное значение не трогает. Читают его пикеры валюты
  эквивалента через `EquivalentCurrencies` (с флагом + текущая; если флаг снят у
  всех — весь список).

Миграция v85 только добавляет колонки (`ALTER TABLE … DEFAULT`), без `UPDATE`:
триггер `trg_<table>_dirty` отправил бы весь справочник в push. Вместо этого
`AppSettings.setReferenceSyncSeq(ctx, 0)` — следующий синк перекачивает поток
`reference`, и общие строки получают `is_shared = 1` (курсор `ledger` не трогается).
До этого синка все строки считаются своими: удаление общей пары локально возможно,
сервер такой tombstone пропустит, а повторный pull вернёт пару.

Удаление своей пары — мягкое, вместе с её живыми курсами, одной транзакцией
(тот же каскад, что `DELETE /api/currency-pairs/{uuid}` на сервере); маршруты
пересчёта, шаги которых используют пару, гасятся целиком в той же транзакции (v93).

### Кошельки и категории — одна таблица

`account` хранит и кошельки, и статьи расходов. Кошелёк отличается наличием строки
в `account_operating` с тем же `_id` — там лежит валюта. Это наследование через
общий первичный ключ, а не отдельные таблицы.

Отсюда `AccountItem.isOperatingAccount()` и представления `v_account_operating`
(все счёта с валютой, у категорий она `NULL`) и `v_account_expanse`
(только те, у кого нет строки в `account_operating`).

Транзакция — всегда перевод между двумя `account`: расход это «кошелёк → категория»,
доход «категория → кошелёк», перевод «кошелёк → кошелёк». Операция
«категория → категория» бессмысленна и отсекается в трёх местах: валидацией в
`TransactionActivity`, пропуском при загрузке в `WalletDbLoader` и защитой от `null`
в `TransactionArrayAdapter`.

**Вид категории (v92, `account.category_kind`).** У обычной категории есть явный вид:
`0` расход, `1` доход, `2` оба (`AccountItem.CategoryKind`, `fromValue` приводит
значение вне `0..2` к «Оба»). У кошелька и системной категории он всегда «Оба» и в
интерфейсе не показывается. По нему окно операции делит «Статью расхода» и «Статью
дохода»: `TransactionActivity` и `OperationTemplateActivity` кладут в intent пикера
extra `AccountPickerActivity.cCategoryKind` (`0` расход, `1` доход), а
`AccountPickerActivity.buildRows` отдаёт решение чистому классу `CategoryKindFilter`
(категория видна, если её вид равен виду операции или «Оба»; уже выбранная в этой
операции категория и приоритетные кандидаты ИИ/импорта остаются в списке при любом
виде). Остальные вызовы пикера (справочник, перенос между категориями, прощение
долга) extra не передают и видят все категории. Вид задаётся чипами
`CategoryKindChips` (`view_category_kind.xml`) в «Новой категории» (по умолчанию
«Расход») и в карточке категории; запись — `WalletDbCRUD.InsertAccount`/`UpdateAccount`
с видом. Вид идёт на сервер в каждой строке `account` (без него wallet-api отвечает
`400 invalid_row`), а на `GET /sync/pull` приходит вместе со строкой: нет поля —
«Оба». Разметку существующих категорий по операциям делает сервер (wallet-api,
миграция `000041`), локально её нет: на шаге v92 колонка добавляется со значением `2`,
строки не помечаются неотправленными. Стартовый набор (`seed.json`) задаёт вид своих
категорий (23 расходные, 4 доходные), JSON-экспорт пишет `category_kind` у обычных
категорий, а импорт читает его необязательным.

### Категории по умолчанию (openspec commission-default-category)

В «Настройках» → «ВВОД ОПЕРАЦИЙ» можно выбрать категорию, которая подставляется в операцию:
для комиссии перевода (`DefaultCategoryRole.COMMISSION`) и для «Корректировки остатка»
(`ADJUST_PLUS` при Δ > 0, `ADJUST_MINUS` при Δ < 0). Выбор лежит только на телефоне
(`AppSettings.getDefaultCategoryUuid`/`setDefaultCategoryUuid`, по ключу на роль), не
синхронизируется и схему БД не меняет.

- **Хранится нормализованный uuid** (строчные, без дефисов), не `_id`: локальный uuid бывает с
  дефисами и без, а `_id` меняется при пересборке справочника. `AccountItem` uuid не несёт,
  поэтому `DefaultCategories.uuidOf`/`idOf` ходят в `account` SQL-ом.
- **Один резолвер** — `DefaultCategories.resolve(ctx, role)`. Категория годится, если это обычная
  категория (не кошелёк), не в архиве, не удалена, подходит по виду (`CategoryKindFilter`) и не
  системная; исключение — системная «Комиссия за перевод» для роли комиссии. «Перевод» и
  «Переоценка» не годятся никому. Не годится или не выбрана — `null`: **ничего не
  подставляется**, запасной системной категории нет. Сохранённый uuid не стирается, поэтому
  возврат из архива снова включает выбор.
- **Комиссия.** `CommissionBlock.defaultAccount` возвращает результат резолвера. `TransactionForm`
  и `OperationTemplateActivity` без категории при комиссии больше нуля не пишут и показывают
  «Выберите категорию» (`DefaultCategories.commissionNeedsCategory`); прежнего молчаливого
  `GetOrCreateSystemCategory` для комиссии там нет. Импорт выписки по-прежнему сам заводит
  системную комиссию, если файл на неё ссылается. Перевод по-прежнему находит комиссию по
  `operation_link.type`, а не по категории, поэтому любая обычная расходная категория безопасна.
- **Корректировка остатка.** `BalanceAdjustDialog.nextCategory` — чистая функция: подставленное
  настройкой переключается вместе со знаком Δ, выбранное вручную остаётся, пока подходит виду,
  иначе очищается и настройкой не заменяется.
- **Переоценка актива и перевод выбрать нельзя**: они опознаются по системным категориям
  (`isSystemRevaluation`, мост «Перевод» в `WalletDbLoader`), подмена сломала бы ленту и итоги.
  В «Настройках» их строки («Категория перевода», «Категория переоценки») только показывают
  категорию и по тапу объясняют запрет; нет такой категории на телефоне — строка скрыта.
- **Выбор в настройках** — тот же `AccountPickerActivity`: `buildDefaultCategoryIntent` кладёт
  `cDefaultRole`, список фильтруется `DefaultCategories.isAcceptable`, над списком чип «Не
  подставлять» (результат `cDefaultReset`).

### Капитальные активы и «Переоценка» (v89)

Кошелёк может быть **капитальным активом** — квартира, машина, прочее (openspec
`capital-assets`). Признак — строка `account_asset` по образцу `account_operating`:
общий первичный ключ (`_id` = `account._id`, `uuid` = `account.uuid`), колонки
`asset_type` (1 — недвижимость, 2 — авто, 3 — прочее), `include_in_net_worth`
(входит ли актив во «Всего с капиталом»), `comment` и колонки синка. Снятие признака —
мягкое удаление строки, повторная пометка оживляет ту же строку
(`WalletDbCRUD.SetAccountAsset`/`ClearAccountAsset`); вторая строка с тем же uuid
не появляется. У категорий строки не бывает. Признак читают `LoadAccounts`
(`AccountOperatingItem.AssetInfo`, `null` — ликвидный кошелёк) и
`LoadBalancesPerWallet` (`WalletBalanceRow.assetType`/`includeInNetWorth`).

Деньги в актив идут обычным переводом. Изменение его стоимости — **переоценка**:
одна проводка между активом и третьей системной категорией «Переоценка»
(`account.system_kind = 3`, `AccountItem.SystemKind.REVALUATION`). Она заводится
лениво (`WalletDbCRUD.GetOrCreateRevaluationCategory`); если обычная категория с
именем «Переоценка» уже есть, системная получает имя «Переоценка активов» — чужую
категорию в системную не превращаем, её прошлые проводки ушли бы из расходов.
Исключение из дохода и расхода идёт по `system_kind`, поэтому две системные
«Переоценки» с разных устройств безвредны.

### Долги: контрагенты и займы (v91)

Заём — обычный кошелёк со строкой `account_debt` (openspec `debts`, design D1) по
образцу `account_asset`: `_id` = `account._id`, `uuid` = `account.uuid`, колонки
`counterparty_uuid`, `comment`, `due_date` (`yyyy-MM-dd` или `null`) и колонки синка.
Знак баланса — направление: «+» мне должны, «−» я должен. Один заём — один кошелёк;
у контрагента их может быть несколько, в том числе в одной валюте
(`WalletDbCRUD.CreateDebtWallet`: имя «<контрагент> · <ISO>», при совпадении —
« · 2», « · 3»). Снятие признака — мягкое удаление, повторная пометка оживляет ту же
строку (`SetAccountDebt`/`ClearAccountDebt`). Кошелёк не бывает сразу активом и
займом: `SetAccountDebt` отказывает активу, `SetAccountAsset` — займу.

Контрагент — синхронизируемая `counterparty` (имя, комментарий, `icon_uuid`,
`is_archived`). Имя уникально среди живых тем же ключом, что у счёта
(`uq_counterparty_name` по `AccountNames.keySql`, как на сервере); пробелы по краям
обрезаются до записи (`NormalizeCounterpartyName`). Удалить можно только без живых
займов (`DeleteCounterparty` → `hasDebts`). Займ ссылается на контрагента по uuid,
поэтому переименование кошельки не трогает. Привязка к контакту телефона —
локальная `counterparty_contact` без колонок синка и без dirty-триггера.

Признак читают `LoadAccounts` (`AccountOperatingItem.DebtInfo`, `null` — не заём) и
`LoadCounterparties`.

### Шаблоны операций и повторы (v94)

Шаблон операций (openspec `operation-templates`) — заголовок `operation_template`
(название, комментарий, необязательная общая сумма) и упорядоченные шаги
`operation_template_step`: шаг — одна проводка «откуда → куда» с режимом суммы
(`0` фикс, `1` % от общей суммы, `2` остаток; ровно один «остаток») и необязательной ролью
`commission_of_num` — «комиссия к шагу N». Расписание — колонки заголовка
(`frequency` … `last_date`), «всё или ничего» (`CHECK`): без частоты шаблон ручной, с
частотой — это повторяющаяся операция. До v94 повтор был отдельной таблицей
`recurring_operation` с одной проводкой; шаг миграции v94 переносит каждое правило в
шаблон с одним шагом «остаток» (`last_date`, `is_active` дословно, название — комментарий,
иначе имя «другой стороны») и удаляет таблицу.

С v96 (openspec `sync-operation-templates`) шаблоны синкаются: оба типа — и ручной, и с
расписанием — общие для устройств леджера. У таблиц есть колонки синка (`dirty`,
`deleted_at`, `updated_by_device`) и dirty-триггеры, удаление мягкое (шаги гасятся вместе с
шаблоном), у шага вместо `UNIQUE(template_id, num)` обычный индекс: после слияния правок
двух устройств номера могут совпасть, их выравнивает `SyncEngine.renumberTemplateSteps`.
Состояние запуска — `is_active` и `last_date` — **локальное**: на сервер не уходит и из
загрузки не приходит; шаблон с другого устройства появляется выключенным, а правка
расписания там у включённого здесь шаблона сдвигает `last_date` на последний повтор не
позже сейчас (повторы за прошлое не досоздаются). Запись только этих двух колонок
(`updateSchedule`) идёт через `dirty = 2`, чтобы не помечать шаблон неотправленным.
Шаги ссылаются на счета `ON DELETE CASCADE`, а триггер `operation_template_account_delete`
(BEFORE DELETE на `account`) убирает шаблон целиком: без одного шага (например, комиссии) это
был бы уже другой шаблон. Мягкое удаление счёта шаблон не трогает — он становится серым с
пометкой «Нет счёта» (`OperationTemplate.unavailable`), не запускается и не генерирует
повторы; замена счёта в форме возвращает его.

Повторы по расписанию создают все устройства, где оно включено, поэтому их `uuid`
детерминированный (`TemplateUuids`: UUID v5 от `uuid` шаблона, момента повтора до минуты и
`uuid` шага; связка комиссии — с меткой `commission`; `uuid` перед хешем нормализуются).
Сумма и комментарий в хеш не входят. Перед вставкой генератор ищет операцию с таким `uuid`
(включая мягко удалённую): нашёл — повтор пропущен, но `last_date` всё равно сдвигается.
Ручной запуск (`apply`) по-прежнему пишет случайные `uuid`.

Код:
- `TemplateLayout.expand` (без Android, `BigDecimal`) раскладывает общую сумму по шагам:
  фикс как есть, процент `HALF_UP` до точности валюты, остаток = общая − Σ и строго больше
  нуля (иначе `Overflow`, «Фиксированные суммы и проценты больше общей суммы»). Одна функция
  на экран запуска, генератор и `ReminderWorker`.
- `OperationTemplatesDb.apply` — единая точка записи: в одной транзакции проводки по шагам
  (дата запуска, новые uuid, комментарий шага или шаблона), затем связки комиссии
  `LinkOperations(main, commission, COMMISSION)` (`operation_link.type = 1`, как у комиссии
  в окне операции) и `DebtAutoArchive`.
- `TemplateSchedule` — прежнее расписание правила без изменений логики
  (`occurrencesBetween`, `nextOccurrence`, `describeSchedule`).
- `OperationTemplatesDb.generateDue` — для каждого включённого шаблона с расписанием на
  каждый наступивший повтор после `last_date` пишет все шаги с общей суммой шаблона тем же
  кодом, что `apply`; шаблон с мягко удалённым счётом или ошибочной раскладкой пропускается
  без сдвига `last_date`. Вызывают `RecurringWorker`, `SyncWorker`, открытие таба.
- `ReminderWorker.hasEnteredToday`: операция «как у шаблона с расписанием» (счета и сумма
  шага раскладки при его общей сумме) не считается внесённой; ручные шаблоны — считаются.
- Экраны: `OperationTemplateListActivity` («Ещё» → «Шаблоны операций»),
  `OperationTemplateRunActivity` (запуск), `OperationTemplateActivity` (форма; блок
  комиссии — общий с окном операции `view_commission_block.xml` + `CommissionBlock`).
  «Сохранить как шаблон» в окне «Новая операция» открывает форму заполненной.

### Представления

| Представление | Что делает |
| --- | --- |
| `v_account_operating` | Счёта с валютой (`LEFT JOIN account_operating`) |
| `v_account_expanse` | Счёта без валюты, то есть категории |
| `v_currency_conversion` | Раскрывает каждую пару в **два** направления: прямое и обратное с флагом `is_reverse` (шаги маршрутов из `currency_conversion` сюда с v93 не подмешиваются) |
| `v_currency_conversion_rate` | Курс на дату с уже применённым `1.0/rate` для обратного направления; через `UNION` добавляет тождественный курс 1 валюты к себе с датой `2000-01-01` и составные курсы из кэша `currency_rate_derived` (v93, см. «Маршруты пересчёта») |
| `v_operation` | Операция с именами счётов и валютой; `is_revaluation` — 1, если одна из сторон — счёт с `system_kind = 3` (v89); `acc_from_is_debt`/`acc_to_is_debt` — 1, если сторона — заём (живая `account_debt`, v91) |
| `v_operation_eq` | Операция с курсом на свою дату и суммой в эквиваленте; пробрасывает `is_revaluation`, `acc_from_is_debt`, `acc_to_is_debt` |

`is_revaluation` — единственное место, где решается «это переоценка». Её используют
отчёты дохода и расхода (`GenerateIncomeReportByAccount`/`GenerateExpanseReportByAccount`)
и плитки-фильтры (`DataFilter.OperationKind.income/expense`, а для уже загруженной
операции — `DataFilter.matchesKind`): переоценка, в том числе заведённая вручную на
«Переоценку», не доход и не расход. Признак не фильтрует `deleted_at` счёта — так
же, как у wallet-api.

Два приёма стоит держать в голове.

Во-первых, `v_currency_conversion` избавляет запросы от необходимости знать, в какую
сторону задана пара: достаточно спросить курс `from → to`, обратный посчитается сам.

Во-вторых, `UNION` с тождественным курсом в `v_currency_conversion_rate` означает,
что пересчёт валюты в саму себя всегда находит курс 1 — отдельная ветка «если валюты
совпадают» в вызывающем коде не нужна.

### Маршруты пересчёта и составные курсы (v93)

Если прямой пары нет, курс берётся по явному **маршруту** `BTC → EUR → RUB` или, по
умолчанию, через USD — те же правила и приоритет, что на сервере (wallet-api, функция
`rate_on`): прямой курс → явный маршрут → кросс через USD. Маршрут хранится шагами в
`currency_conversion` (`num` 1…3, пара, `is_reverse`), создаётся и удаляется на экране
«Маршруты пересчёта» (`CurrencyRoutes`), синхронизируется как остальные справочники.

Составные курсы считает Java (`DerivedRates`) и кладёт в таблицу-кэш
`currency_rate_derived(from, to, date, rate)`, которую `v_currency_conversion_rate` добавляет
к прямым строкам, — поэтому запросы потребителей (шаблон «Курс на дату» ниже) не меняются.
Считаются только курсы в валюты эквивалента (`show_in_equivalent = 1`) и обратные им. Любое
изменение курса, пары, валюты или шага маршрута помечает кэш устаревшим
(`derived_rates_state.stale`, триггеры), `DerivedRates.ensureFresh` перестраивает его целиком
при выдаче базы (`WalletDbHelper.getWritableDatabase`, `Singleton`). Вьюха «всё в SQL» не
подошла: на сервере она не вычислялась за разумное время (openspec currency-conversion-routes).

### Курс на дату

Везде, где нужен курс, применяется один шаблон: сначала `max(date)` не позже нужной
даты, затем join обратно к представлению по этой дате.

```sql
LEFT JOIN (SELECT from_currency_id, to_currency_id, max(date) max_date
           FROM v_currency_conversion_rate WHERE date <= ?
           GROUP BY from_currency_id, to_currency_id) mx
       ON mx.from_currency_id = c._id AND mx.to_currency_id = ?
LEFT JOIN v_currency_conversion_rate vccr
       ON vccr.from_currency_id = mx.from_currency_id
      AND vccr.to_currency_id   = mx.to_currency_id
      AND vccr.date             = mx.max_date
```

## Расчёт балансов

Баланс кошелька — разница поступлений и списаний до даты:

```sql
round(coalesce(opt.amount_to, 0) - coalesce(opf.amount_fr, 0), c.precision)
```

где `opt` — сумма операций с `acc_to_id = кошелёк`, `opf` — с `acc_fr_id = кошелёк`,
обе с условием `date < ?`.

Единственная реализация живёт в `WalletDbLoader.LoadBalancesPerWallet` и логирует
свой SQL и параметры в logcat под тегом `WalletDbLoader`. Она обслуживает оба места:

- `BalanceReportActivity` — построчный список кошельков
- `GenerateReportGetBalanceToDate` — суммирует её результат для полей
  «баланс на начало / на конец» в `ReportActivity`

С v89 итог карточки периода (`GenerateReportGetBalanceToDate`) — **только ликвидные**
кошельки: строки с `assetType != null` пропускаются. Капитал считает
`GenerateCapitalToDate` из тех же строк: «Капитал» — все активы, «Всего с
капиталом» — ликвидные плюс активы с `include_in_net_worth`. Неполнота та же, что у
итога: строка без курса не пересчитывается 1:1, а помечает сумму `~`. Поэтому
покупка квартиры переводом уменьшает «На конец» на её цену без расхода, а «Всего с
капиталом» не меняется — «Капитал» и «Всего с капиталом и долгами» в деталях строки
«Прочее» карточки это и объясняют.

С v91 (openspec `debts`, design D9) из итога выпадают и **займы** —
`WalletBalanceRow.isLiquid()` = ни актив, ни заём. Займы считает
`GenerateDebtsToDate` из тех же строк: «Мне должны» — сумма положительных остатков
займов, «Я должен» — сумма модулей отрицательных, «Всего с долгами» = ликвидные +
«Мне должны» − «Я должен»; знак берётся из остатка в валюте займа, так что заём без
курса всё равно попадает в нужную строку как `~`. В «Всего с капиталом» займы не
входят. Выдача займа уменьшает «На конец» без расхода, «Всего с долгами» не меняется.
Строки долгов показываются, только если есть хоть один живой заём
(`HasDebtWallets`).

Для сверки периода — `GenerateDebtFlowForPeriod`, «В долг / из долга»: проводки, где
ровно одна сторона — заём (`acc_from_is_debt <> acc_to_is_debt`), а другая не актив;
со знаком «−», если заём — получатель. Прощение (заём ↔ категория) тоже сюда: оно уже
в доходе или расходе, а ликвидный «Итог» не изменился, и строка его гасит. Итог:
«На конец − На начало = Доход − Расход + В долг / из долга + движение капитала +
курсовая разница».

Раньше у отчёта за период был свой SQL (`getBalancesToDate`), и цифры расходились.
Теперь источник один. Константа `getBalancesToDate` всё ещё используется другими
отчётными методами того же класса.

### Три состояния эквивалента

`WalletBalanceRow` различает не два случая, а три, и от этого зависят и отображение,
и итоги:

| `hasEq` | `approx` | Значит | Показ |
| --- | --- | --- | --- |
| `true` | `false` | Кошелёк уже в валюте эквивалента | число без пометки |
| `true` | `true` | Пересчёт по курсу | `≈ ` + число |
| `false` | — | Курса к валюте эквивалента нет | `~` без числа |

Два знака различаются по смыслу и не взаимозаменяемы: `≈` значит «число посчитано,
но через курс», `~` — «числа нет». Поэтому в агрегатах `~` перекрывает `≈`: сумма,
из которой выпал кошелёк, занижена на неизвестную величину, и это более сильное
предупреждение, чем округление. Логика собрана в `BalanceReportActivity.totalMarker`
и в `AdapterUtils`:

```java
String aproxSign = isIncomplete ? "~" : isAprox ? "≈" : "";
```

`EquivalentResult` несёт оба признака: `approxEq` (был пересчёт) и `incomplete`
(что-то не удалось пересчитать и было исключено из суммы). Перегрузки
`AdapterUtils.setAmountText`, принимающие `EquivalentResult`, передают оба —
вызовы, передающие только `boolean isAprox`, трактуются как «пересчёт», то есть `≈`.

Ключевое место — **отсутствие `coalesce` на курсе** в SELECT:

```sql
round(vccr.rate * (coalesce(opt.amount_to, 0) - coalesce(opf.amount_fr, 0)), 2) balance_eq
```

Если поставить сюда `coalesce(vccr.rate, 1)`, то `balance_eq` перестанет быть `NULL`,
`hasEq` всегда окажется `true`, а кошельки без курса молча войдут в итоги по курсу 1:1
и завысят их. Так и было до правки.

`ORDER BY balance_eq DESC` при этом оставляет строки без эквивалента в конце списка:
в SQLite `NULL` меньше любого значения.

Итоги считаются по всем строкам с `hasEq`, а строки без него исключаются и помечают
сумму как приблизительную — исключение кошелька занижает итог, поэтому пометка нужна
в обоих случаях.

Тот же принцип в списке счётов: `AccountOperatingItem.getBalanceEq` возвращает
`Double` и `null` при отсутствии курса. Раньше он отдавал `-1` как признак
«посчитать нельзя», из-за чего кошелёк с отрицательным балансом (кредитка, овердрафт)
показывался как `~` вместо своего эквивалента.

## Точность

Точность — не константа, а поле:

- `currency.precision` — знаков в суммах этой валюты (миграция ставит 2)
- `currency_pair.precision` — знаков в курсе пары (миграция ставит 5)

Форматирование идёт через `AdapterUtils.getFormat(precision)` с кэшем
`DecimalFormat` по числу знаков. Класс — **`android.icu.text.DecimalFormat`**,
а не `java.text.DecimalFormat`; при работе с результатом нужен тот же импорт,
иначе компилятор не приведёт типы.

Тот же `precision` ограничивает ввод в полях суммы через `InputFilter`.

## Миграции

`DATABASE_VERSION = 96` в `WalletDbHelper` (v96 — шаблоны операций синкаются: колонки синка
и dirty-триггеры у `operation_template`/`operation_template_step`, у шага `UNIQUE(template_id,
num)` заменён индексом (пересборка таблицы), существующие строки `dirty = 1`, поднят
однократный перечит ledger и повторная отправка, см. `upgradeTemplatesToSyncV96`;
v95 — `currency_pair_rate` без PRIMARY KEY
`(пара, дата)`: ключом живых курсов стал частичный `uq_currency_pair_rate_live`
(`WHERE deleted_at IS NULL`), так что удалённый курс не занимает дату, см.
`rebuildRateTableWithoutPk`; v94 — шаблоны операций; v92 — колонка `account.category_kind`,
`INT NOT NULL DEFAULT 2`, без пометки строк неотправленными, см. «Кошельки и
категории — одна таблица»; v91 — таблицы `counterparty`,
`account_debt` с триггерами dirty и индексами uuid, локальная `counterparty_contact`,
колонки `acc_from_is_debt`/`acc_to_is_debt` во вьюхах и тот же флаг перечита
ledger, что у v89, `upgradeToDebtsV91`, см. «Долги: контрагенты и займы»;
`CreateViews` сама создаёт таблицы долгов (`CreateDebtTables`, `IF NOT EXISTS`) —
вьюхи джойнят `account_debt`, а их пересоздают и шаги до v91; v90 — возврат
серверных иконок; v89 — таблица `account_asset` с триггером
dirty и индексом uuid, колонка `is_revaluation` во вьюхах и флаг однократного
перечита ledger, `upgradeToCapitalAssetsV89`, см. «Капитальные активы и
„Переоценка“» и «Синхронизация»; общие `createSyncTriggers`/`createUuidIndexes`
пропускают `account_asset`, пока её нет, — их зовут и старые шаги v72/v82;
v88 — `from_seed` у `account`, `currency`,
`currency_pair`, см. «Синхронизация» → «Встроенный набор и подключение к кошельку»;
v87 — таблица `sync_reload_seen`, см.
«Синхронизация» → «Удалённые строки»; v86 — `icon.origin`, см. «Иконки с
сервера и свои»; v85 — `currency.show_in_equivalent`, `currency.is_shared`,
`currency_pair.is_shared`, см. «Свои и общие валюты и пары»).

`onUpgrade` разветвляется по порогу 68. Для 68 и выше — инкрементальные `ALTER TABLE`
(69 добавила `currency.precision`, 70 — `currency_pair.precision`, 71 — таблицу
`operation_link`, 72 — четыре колонки синка на все 9 синхронизируемых таблиц плюс
первые настоящие триггеры схемы, см. [`schema/README.md`](../schema/README.md), раздел «v72 —
синхронизация с сервером», и `org/docs/TODO_mobile_sync.md`, Фаза 3). Для более
старых баз — полное пересоздание: `DROP` всех представлений и таблиц в порядке
зависимостей, затем `onCreate`. Данные при этом теряются.

Новая миграция — это новый блок `if (oldVersion < N)` **и** правка соответствующего
`CREATE TABLE`, иначе чистая установка и обновление разойдутся. С v72 это верно и
для представлений: раньше `CreateViews` вызывалась только из `onCreate`/полного
пересоздания, теперь шаг `oldVersion < 72` зовёт её и поверх уже существующей базы
(сама она безопасна для повторного вызова — начинает каждый блок с `DROP VIEW IF
EXISTS`).

`getWritableDatabase` переопределён и включает `PRAGMA foreign_keys = ON` — на
readable-соединении внешние ключи не проверяются.

### Один uuid — одна операция (v83)

С v83 у `operation` уникальный индекс `ux_operation_uuid` по
`lower(replace(uuid, '-', ''))` — тем же правилам, по которым uuid ищет pull
(`SyncEngine.localUuid`: с дефисами и без, любой регистр). На сервере
`operation` — `PRIMARY KEY (ledger_id, uuid)`: две локальные строки с одним uuid
после синка расходятся с ним (на телефоне две траты, на сервере одна). Повод —
импорт выписки, который пишет операции с заранее известным uuid (`row_id` строки,
change `add-ai-statement-import`).

Шаг `oldVersion < 83` сначала сводит дубли (`WalletDbHelper.dedupeOperationUuids`):
на uuid остаётся одна строка — живая, с меньшим `_id`; лишние помечаются
удалёнными **и получают новый uuid**. Со старым их tombstone при синке удалил бы
на сервере ту операцию, которую представляет оставшаяся строка.

Вставка с заданным uuid — `WalletDbCRUD.InsertOperationWithUuid`: живая с этим
uuid уже есть — `UUID_TAKEN`, вторая не создаётся; удалённая есть — та же строка
получает новые поля и `deleted_at = NULL`. Обычный `InsertOperation` по-прежнему
ставит случайный uuid.

## Иконки

Хранятся в базе как BLOB, не в ресурсах: пользователь добавляет свои из галереи.

Путь добавления: галерея → системный кроп 1:1 → `resizeBitmap` до 256×256 →
`compress(WEBP, 85)` → `INSERT`.

Две вещи здесь неочевидны.

`ICON_SIZE_PX = 256` выбран по фактическому потреблению: самая крупная отрисовка —
`Icon.getBitmap64()` (164 px) и ячейка сетки 48 dp (192 px на xxxhdpi). Прежние 512
были избыточны.

Результат кропа забирается **через временный файл** в `getCacheDir()`, а не через
`return-data`: битмап 512×512 ARGB весит около 1 МБ и не проходит лимит
Binder-транзакции (~500 КБ), из-за чего extras приходили пустыми. Файл отдаётся
кроп-приложению как `FileProvider`-Uri, поэтому в `file_provider_paths.xml` есть
`cache-path`. Второй путь там — `external-files-path` `Download/`: «Экспорт базы» на
всех версиях пишет в папку приложения `Android/data/<пакет>/files/Download`
(`ExportActivity.exportDir`, без разрешений; общая `Download/` на Android 8–9 падала
с `Permission denied` — android-wallet#38). Если кроп-приложения нет, пользователь отменил кроп или файл нечитаем —
срабатывает кадрирование по центру.

`icon.icon_type` группирует иконки на экране: `0` — категория, `1` — флаг.
Порядок значений в `Icon.IconType` подогнан под уже лежащие в базе данные.
`IconType.fromValue` возвращает `CATEGORY` для всего, кроме `1`.

### Иконки с сервера и свои (v86)

Общий набор иконок ведёт администратор на сайте (wallet-web → `POST
/api/admin/icons` в wallet-api), телефон иконки по умолчанию **только скачивает**: в
`POST /sync/push` нет таблицы `icon`, `POST`/`HEAD /sync/blobs` не вызываются
(исключение — «Отправка своих иконок» ниже). Скачивание
не изменилось — строка `icon` из `GET /sync/pull`, байты новой иконки —
`GET /sync/blobs/{sha256}` до транзакции страницы.

`icon.origin` — локальная колонка: `0` — с сервера (пришла через pull или ушла на
сервер до v86), `1` — своя (галерея, `seed.json`). Миграция v86 делает своими иконки,
которые ещё ждали отправки (`dirty = 1`), и обнуляет `dirty` у всех иконок —
условием `WHERE dirty <> 0`, иначе `trg_icon_dirty` пометил бы чистые строки.

Сервер требует, чтобы `account.icon_uuid`/`currency.icon_uuid` указывали на
существующую иконку. Поэтому у счёта или валюты со своей иконкой в push уходит
**заместитель** (`sync/IconSubstitutes`, `SyncEngine.PushIconRefs`): живая иконка с
сервера с той же картинкой (SHA-256 байт = её `content_sha256`), иначе с тем же
именем без учёта регистра, иначе `unknown`. Индекс строится один раз за раунд push.
Локально счёт по-прежнему ссылается на свою иконку. Заместителя нет (иконок с
сервера ещё нет — первый синк чистой установки) — строка и всё, что на неё
ссылается, откладываются (`deferDependents`), в журнале «нет иконки-заместителя
для «<имя>»: строка отложена», исход прохода — «частично»; после pull иконок
следующий проход их отправит.

На pull:

- строка `icon` всегда пишется с `origin = 0`;
- имя новой иконки занято своей — своя переименовывается в «<имя> (своя)»
  («(своя 2)», …); если у своей та же картинка, она и есть эта иконка: получает
  uuid и метаданные серверной и становится иконкой с сервера, байты не качаются
  (так иконки `seed.json` чистой установки не дублируются);
- у счёта или валюты со своей иконкой пришедший `icon_uuid` её заместителя
  `icon_id` не меняет (`SyncEngine.PullIconGuard`, индекс один на страницу) —
  иначе каждый синк затирал бы своё фото эхом собственного push. Другой
  `icon_uuid` (иконку сменили на сайте или на другом устройстве) применяется.

`IconEditDialog` открывает иконку с сервера только для просмотра: картинка, имя и
«Иконка с сервера — изменить или удалить её может администратор на сайте.», без
полей правки, выбора картинки, «Удалить» и «Сохранить». Признак — `Icon.isFromServer`
(`WalletDbLoader.LoadIcons` читает `origin`). Свои иконки правятся и удаляются как
раньше (удаление — жёсткий `DELETE`, используемую не даёт удалить FK).

### Отправка своих иконок (openspec optional-icon-upload)

«Настройки» → «Данные» → «Отправлять свои иконки на сервер». Две настройки в
`AppSettings`: `iconUploadEnabled` — выбор пользователя (по умолчанию выкл, только на
этом телефоне) и `serverIconUploadAllowed` — последнее известное
`capabilities.icon_upload` из `GET /sync/pull` (до первого pull и у старого сервера —
`false`). Отправка идёт, только когда обе истинны (`shouldUploadOwnIcons`); пока сервер
не разрешает, переключатель неактивен с пояснением.

Шаг `SyncEngine.pushOwnIcons` — в `SyncRunner` перед `pushDirty`. Выбор — живые иконки
`origin = 1` (не по `dirty`: включение отправляет и накопленные), кроме тех, чья картинка
уже есть среди иконок с сервера (`IconSubstitutes.hasServerImage`). Каждая иконка — отдельно:
`HEAD`/`POST /sync/blobs` (до 3 попыток), затем свой push-батч с одной строкой `icon`:
ни отказ по флагу, ни `409` по имени одной иконки не откатывают другие иконки и счета.
Принятая становится иконкой с сервера (`markIconFromServer`: `origin = 0`, `dirty = 0`
двумя UPDATE из-за `trg_icon_dirty`), дальше `PushIconRefs` отдаёт её uuid, а не заместителя.

- `403 icon_upload_disabled` на blob или `icons_rejected` в ответе push — шаг прерывается,
  `disableIconUpload` выключает обе настройки и пишет ⚠ «Сервер не принимает свои иконки —
  отправка выключена.»; счета уходят с заместителем, проход остаётся «успешно».
- pull принёс `icon_upload = false` при включённой настройке — то же самое
  (`applyServerIconFlag`).
- HTTP-отказ одной иконки (`409`, `5xx`, исчерпаны попытки) — ⚠ в журнале, иконка остаётся
  своей и повторится следующим проходом; не «проблема», проход не «частично».
- Обрыв сети после всех попыток — проход «нет сети».

Иконка, ставшая серверной (принята или перенята на pull), помечает dirty свои живые счета и
валюты (`redirtyIconDependents`): раньше они ушли с заместителем и иначе так и показывали бы
его на сайте и других устройствах. Перенимание при этом переписывает `counterparty.icon_uuid`
на серверный uuid; во время подключения к кошельку строки не помечаются (`LedgerConnection`
удаляет локальное `dirty <> 0`). После приёма иконки её картинка добавляется в индекс серверных —
вторая своя с той же картинкой не грузится. Сценарии гонок двух устройств — в
`SyncEngineIconScenariosTest` (модель сервера с уникальным именем иконки леджера).

## Загрузка курсов

`CurrencyPairRateListActivity` выбирает источник по составу пары:

- есть `RUB` → ЦБ РФ, `XML_dynamic.asp`, XML в **Windows-1251**, код валюты
  берётся из таблицы `CBR_CODES` внутри активности
- иначе → Frankfurter, JSON

Шаг выборки задаётся в диалоге: каждый день, понедельник каждой недели или
1-е число месяца. Записи вставляются пачкой через `insert or replace`,
так что повторная загрузка того же периода безопасна.

Развязка по двум источникам планируется к замене на один универсальный провайдер,
так что таблица `CBR_CODES` и разбор Windows-1251 — временная конструкция.

## Синхронизация

Пакет `sync/`: `SyncEngine` (push dirty-строк и pull чужих изменений,
протокол — README wallet-api), транспорт `SyncApiClient`, токены `AuthSession`.
Проход целиком (refresh → push → pull → чистка удалённых строк) — `SyncRunner`.
Иконки в push по умолчанию не входят — только скачиваются (см. «Иконки с сервера и
свои»); по настройке свои иконки уходят отдельным шагом перед push («Отправка своих иконок»).

Проход идёт **один на процесс**. Его зовут три места: `SyncWorker` по
расписанию, кнопка «Синхронизировать сейчас» (`IntegrationsActivity`) и экран
«ИИ» перед разбором траты. `SyncRunner` держит текущий проход как `FutureTask`
на своём потоке; если он уже идёт, новый вызов не запускает второй, а ждёт исход
идущего. Раньше кнопка и воркер могли идти параллельно: одни и те же строки
уезжали двумя порциями, два pull двигали курсоры в `AppSettings`.

- `runOnce(ctx)` — ждёт исход до конца (воркер, кнопка).
- `runOnceShared(ctx, timeoutMs)` — ждёт не дольше таймаута и тогда отвечает
  `Status.STILL_RUNNING`; проход не прерывается и доходит до конца в фоне.

Время последнего прохода с исходом `OK`/`PARTIAL` — `AppSettings.getLastSyncSuccessAt`.

### Встроенный набор и подключение к кошельку (v88)

Пустая база заполняется из `assets/seed.json` (`WalletFillData.InsertFirstDictionary`,
openspec `new-user-default-set`): общие категории с именами `{ru, en}` (язык — по
языку телефона при посеве, `CurrencyNames.seedLanguage`), системные `Transfer` /
`Transfer commission`, иконки, валюты с флагами (название — от Android по коду ISO),
пары. Кошельков и курсов нет. Строки набора помечены `from_seed = 1` у `account`,
`currency`, `currency_pair`; правка имени, иконки, кода или символа снимает метку
(`WalletDbCRUD`). Метка локальная, в push не входит. Апгрейд v88 добавляет колонку с 0 —
старые базы ничего «из набора» не имеют.

Общая валюта показывается названием Android на текущем языке (`Currency.getName`),
своя — сохранённым.

**Подключение** — первый проход после входа на базе без строк, бывших на сервере
(чистая установка, переустановка, полная очистка). Признак
`AppSettings.isLedgerConnectionPending` ставит `SyncRunner.startConnectionIfFresh`, снимает
проход с прошедшей отправкой или «Удалить с телефона». Порядок прохода другой:

```
 refresh -> pull (adopt by key) -> connection step -> push -> purge
                                          |
                                          +-- question -> Status.AWAITING_DECISION, no push
```

- Загрузка подключения (`SyncEngine.adoptLocalByKey`): пришедшая валюта (код), пара
  (символ) или счёт (имя по правилу `AccountNames`), совпавшая с неотправленной локальной
  строкой, заменяет её — локальная строка берёт uuid и поля серверной
  (`LedgerConnection.adoptByKey`). Связи по `_id`, поэтому операции и кошельки
  переклеивать не нужно.
- Шаг после загрузки (`LedgerConnection.afterPull`): если на телефоне есть счёт с
  сервера, нетронутые строки набора без ссылок удаляются (системные — нет); если
  остались неотправленные операции и «Перенести» не нажато — вопрос.
- Вопрос «Операции без входа» показывает главный экран (`LedgerConnectionDialog`):
  «Перенести» — проход с отправкой; «Удалить с телефона» — `LedgerConnection.discardOffline`.

### Капитальные активы в синке (v89)

`account_asset` — в `TABLE_ORDER` после `account_operating` (и в `PURGE_ORDER` перед
ней). Push отправляет `uuid, asset_type, include_in_net_worth, comment, deleted` —
ключи по `TableSpec` wallet-api, сервер читает каждый без дефолта. Pull
(`applyAccountAsset`) — копия `applyAccountOperating`: счёт ищется по тому же uuid,
нет счёта — строка откладывается (`PullDeferredRows`). При 409 `duplicate_name`
`resolveAccountConflicts` переклеивает uuid и у `account_asset`, иначе признак ушёл
бы со старым uuid несуществующего на сервере счёта.

Прежняя версия приложения молча пропускала строки `account_asset` в pull, а курсор
ledger уходил дальше. Поэтому шаг БД v89 поднимает флаг
`AppSettings.isLedgerRereadPending`, и `pullAll` один раз читает поток **ledger** с
нуля: reference-курсор и `ledger_id` не трогаются, загрузкой с вычисткой это не
считается (upsert по uuid идемпотентен, удалять нечего). Флаг снимается после первой
применённой страницы (или если поток пуст) — обрыв дальше продолжает с сохранённого
курсора. Свежая установка флага не получает: курсор и так 0.

### Долги в синке (v91)

Порядок таблиц — `account_operating`, `account_asset`, `counterparty`, `account_debt`,
`operation` (как `kApplyOrder` wallet-api); в `PURGE_ORDER` `account_debt` идёт перед
`account_operating`, `counterparty` — после `account`. Push: `counterparty` —
`uuid, name, comment, icon_uuid, is_archived, deleted`; `account_debt` —
`uuid, counterparty_uuid, comment, due_date, deleted`. `icon_uuid` и `due_date` уходят
**всегда**, `null` — «нет»: отсутствие ключа сервер понимает как «оставить прежнее», и
снятый срок не доехал бы. Pull: `applyCounterparty`; `applyAccountDebt` откладывает
строку (`PullDeferredRows`), пока нет счёта с тем же uuid или контрагента, и пишет
`counterparty_uuid` в местном написании.

Пары и символ (`sync-pair-symbol-adopt`): на сервере общая пара и пара кошелька с одним
символом — две строки с разными uuid (два уникальных индекса), на телефоне
`uq_currency_pair_symbol` один. `SyncEngine.resolvePairSymbolConflict` при pull: пара
кошелька заменяет локальную строку с тем же символом (меняется uuid, `_id` и курсы по
нему остаются), общая пара уступает паре кошелька; не удалось заменить — строка остаётся
в `PullDeferredRows`. Флаг `pairSymbolResyncDone` один раз перезагружает потоки с начала
у телефонов, потерявших пары прежней версией.

Конфликты:
- `409 duplicate_name` по `counterparty` (тот же контрагент заведён на двух
  устройствах) — `resolveCounterpartyConflict` берёт uuid выжившего и переклеивает на
  него `account_debt.counterparty_uuid` и `counterparty_contact`; батч уходит заново.
- `409 counterparty_in_use` (удаление контрагента, у которого на сервере остался
  заём; батч откачен) — `reviveCounterparty` снимает `deleted_at`, строка остаётся
  dirty, новый раунд.
- Контрагент пришёл pull'ом удалённым, а у живого займа здесь он указан — остаётся
  живым и dirty (design D12).

После шага v91 перечит ledger идёт тем же флагом, что у v89, а второй флаг
`AppSettings.isDebtsRedirtyPending` один раз помечает dirty все живые `counterparty`
и `account_debt` перед push (`SyncEngine.redirtyDebtsIfPending` из
`SyncRunner`): если APK вышел раньше сервера, push пропускал незнакомые таблицы, а
клиент снимал dirty. Флаг снимается сразу — дальше строки держит сам dirty.

### Удалённые строки

Удаление в UI мягкое (`deleted_at`), строка нужна только до отправки на сервер
(openspec `purge-synced-tombstones`; серверная пара — change
`purge-synced-tombstones` в wallet-api: подтверждения устройств, чистка и
`reset_reason` на сервере).

- **Чистка** — шаг прохода после успешного `pullAll`
  (`SyncEngine.purgeTombstones`): строки с `deleted_at` и `dirty = 0`
  удаляются физически, от листьев к корням (`PURGE_ORDER`), построчно. Строка,
  на которую ссылаются, остаётся: `NO ACTION`-ссылки ловит
  `SQLiteConstraintException`, а две каскадные (`operation_link → operation`,
  `operation_template_step → account`) проверяются явно — иначе удаление унесло бы
  их молча. Ошибка загрузки — чистки нет; ошибка чистки исход не меняет.
- **Удаление неизвестной строки** из pull не создаёт строку (`applyRow`) и не
  пишет «Удалено» в журнал; содержимое удалённой иконки не скачивается.
- **Загрузка с нуля с вычисткой.** Флаг `AppSettings.isFullReloadPending`
  ставится вместе с обнулением обоих курсоров: сброс от сервера (любая
  причина — `ahead` или `purged`; страница выбрасывается), смена кошелька,
  одноразовая перекачка, курсор 0 при уже синкнутых строках. Пока флаг поднят,
  каждая страница пишет uuid своих строк (нижний регистр, без дефисов) в
  `sync_reload_seen` в своей транзакции; курс засчитывает и локальную строку
  той же пары и даты. Когда оба потока догнаны — синкнутые (`dirty = 0`)
  строки без отметки удаляются тем же построчным удалением, таблица
  очищается, флаг снимается. Прерванная загрузка продолжается с сохранённого
  курсора. Свои иконки (`origin = 1`, у них `dirty = 0` всегда) не
  вычищаются.
- `GET /sync/pull` передаёт `ledger_id` — леджер, к которому относится курсор
  (`AppSettings.getSyncLedgerId`), если он известен: сервер засчитывает курсор
  как подтверждение только для своего леджера.

`AuthSession.ensureFresh` — `synchronized`: refresh-токен одноразовый, и два
параллельных refresh (проход синка и запрос экрана «ИИ») отдали бы один и тот же
токен — второй получил бы 401 и ложное «Нужна повторная авторизация». Запросы вне
синка зовут `ensureFreshForRequest`: refresh только если access-токен истекает
меньше чем через минуту.

Причину сетевой ошибки объясняет `sync/NetworkErrors` (explain-network-errors). Она
определяется по типу `IOException` и цепочке `getCause()`: сертификат не доверен,
просрочен, на другое имя, прочий TLS, DNS, отказ соединения, таймаут. Для каждой
причины есть полный текст с подсказкой (диалог синка, экран входа) и короткий (строка
Telegram). Исход `ensureFresh` — enum без причины, поэтому последнее `IOException`
обновления сессии хранится в `volatile` поле `AuthSession`. Его читают `SyncRunner` и
`TelegramLinkClient` через `lastNetworkErrorText` / `lastNetworkErrorShort`.

### Вход на сервер: Google и по паролю (add-password-login)

Экран входа — `SyncLinkActivity` («Ещё» → «Интеграции» → «Связь с Google аккаунтом»).
При открытии он запрашивает `GET /auth/methods` и строит экран по ответу сервера: форма
«Email / Пароль» и кнопка «Войти» (`password`), «Создать аккаунт» (если `registration`),
«Войти через Google» (`google`). Набор способов задаёт сервер (`AUTH_METHODS`), новый APK
не нужен. Недоступность методов — текст «Не удалось связаться с сервером (<адрес>): <причина>»,
экран остаётся открытым.

Чистая логика — `sync/PasswordAuth` (разбор методов, классификация ответов `401/403/429/…`,
округление `Retry-After` вверх до минут, проверки регистрации, схема адреса), тексты ошибок —
`sync/PasswordAuthMessages` (ru и en). Сам запрос шлёт `SyncLinkActivity` через общий
`HttpClients`. Вход по паролю — `POST /auth/login` с `device_id` установки, именем устройства и
`platform: "android"`; ответ (пара токенов) сохраняется тем же `onLinked`, что и после Google:
`TokenStore`, email, снятие «нужна повторная авторизация», сброс курсоров синка при смене
аккаунта. Регистрация — `POST /auth/register` (всегда `202`, не открывает сессию), затем сразу
вход теми же данными; `401` после регистрации значит «адрес занят чужим паролем».

Пароль нигде не хранится: поля пароля с `android:saveEnabled="false"` (поворот экрана их
очищает), в логи тело запроса не пишется, после успеха поля очищаются. Над полями — предупреждение,
если адрес сервера начинается с `http://` (решает сервер: без `ALLOW_INSECURE_AUTH` он отвечает
`403 insecure_transport`).

`res/xml/network_security_config.xml`: доверие системным **и пользовательским** CA и
разрешён cleartext. Пользователь со своим сервером может поставить корневой сертификат своего CA на
телефон и указать `https://`-адрес; домашний `http://` без TLS продолжает работать.

## Капитальные активы на экранах

- **Карточка периода** (`view_period_summary.xml`, `BaseTabActivity.refreshOtherSection`):
  под балансами одна строка «Прочее» (`otherRow`) с суммой `Итог − (Доход − Расход)` и
  стрелкой; тап по строке раскрывает детали (`otherDetails`): «Капитал: изменение»,
  «Капитал» (если на телефоне есть хоть один актив, `WalletDbCRUD.HasAssets`),
  «Долги: изменение», «Мне должны», «Я должен», «Курсовая разница» и «Всего с капиталом
  и долгами». Расчёт и условия видимости — в чистом классе `SummaryOther`, активность
  только рисует. Раскрытие — поле экрана (`otherExpanded`): начальное значение из
  `AppSettings.isSummaryOtherExpanded` («Раскрывать «Прочее» при открытии», по умолчанию
  выключено) читается при открытии экрана, ручное нажатие настройку не меняет и
  переживает смену периода и поворот (`onSaveInstanceState`). «На начало», «На конец» и
  «Итог» — ликвидные.
  Скрытие карточки (openspec `hide-summary-amounts`): настройка `AppSettings.isHideSummaryAmounts`
  («Скрывать суммы итогов», по умолчанию выключена, только локальная). Когда она включена и
  экран не раскрыт (поле `summaryRevealed`, как `otherExpanded`: при открытии `false`, живёт в
  `onSaveInstanceState`, настройку не пишет), `BaseTabActivity.applySummaryVisibility()` ставит
  `balanceState` в `GONE`, а вместо него показывает полосу `summaryCollapsed` (32dp,
  «Показать суммы»). Тап по полосе раскрывает карточку, кнопка `summaryEye` («глаз» в строке
  «На начало») сворачивает её обратно. Цифры считаются как всегда и лежат в скрытой карточке, так
  что раскрытие не ходит в базу; условие свёрнутости — чистая `SummaryMask.isCollapsed`. При
  возврате из «Настроек» `onResume` сверяет настройку с `appliedHideSetting` и сбрасывает
  раскрытие.
- **Таб «Кошельки»** (`AccountActivity`): при наличии активов или займов — секции
  «Ликвидные», «Капитал», «Долги» (`wallet_section_header.xml`) со своими суммами на конец
  периода; сортировка «самый толстый первым» — внутри секции, опустевшая после фильтра секция
  не показывается. Над списком — чипы секций и «Показывать архивные» (см. «Флаг архива и
  авто-архив займа»). Колонка изменения за период у актива включает переоценку — это и
  есть изменение его стоимости.
- **Выбор счёта** (`AccountPickerActivity`): при вводе операции активы стоят после
  всех ликвидных кошельков при любой сортировке, «Переоценка» скрыта; в справочнике
  «Кошельки и категории» — панель «Фильтры» (см. «Раскладка экранов-справочников»), у актива —
  подпись типа. «Статья расхода» и
  «Статья дохода» показывают категории только своего вида и вида «Оба» (extra
  `cCategoryKind`, см. «Кошельки и категории — одна таблица»).
- **«Новый кошелёк» и карточка кошелька** (`view_asset_fields.xml`, `AssetFields`):
  «Капитальный актив», «Тип актива», в карточке ещё «Учитывать во „Всего с
  капиталом“». Запись — в одной транзакции с остальным сохранением. После любой
  записи (и удаления) — `markDataChanged()`: «Операции» — другая Activity в стеке,
  `onActivityResult` до неё не доходит, и без ревизии карточка периода показывала
  старые итоги до смены даты (android-wallet#42).
- **Признак с другого устройства**: `SyncEngine.applyAccountAsset` пишет в журнал
  синка тип «Признак актива» (и push — тоже): пометка меняет только `account_asset`,
  а `SyncRunner` поднимает ревизию лишь при непустом журнале.
- **Переоценка** (`RevaluationDialog`, кнопка «Переоценить» у актива): дата и новая
  оценка, строка «Сейчас: … · Разница: …». `WalletDbCRUD.WriteRevaluation` пишет одну
  проводку на |Δ| (Δ = оценка − баланс по проводкам до конца дня,
  `WalletDbLoader.LoadAccountBalanceAt`) на конец выбранного дня с комментарием
  «Оценка: …», Δ = 0 — «Оценка не изменилась». После — `markDataChanged()` и синк в фоне.
- **Лента** (`TransactionArrayAdapter`, `TYPE_REVALUATION`,
  `transaction_item_revaluation.xml`): актив, подпись «Переоценка», «+»/«−» цветом
  перевода. В итог дня не входит (`OperationItem.getMovementAmountEq` даёт 0).

### Перенос операций категории в актив

Если раньше квартиру вели категорией расходов, её операции можно перенести в актив:
действие «Перенести операции в актив» в карточке обычной категории (есть, только если
есть активы) → выбор актива → подтверждение с числом операций →
`WalletDbCRUD.MoveCategoryToAsset`, одной транзакцией:

- кошелёк в валюте актива — сторона-категория заменяется активом: расход становится
  переводом «кошелёк → актив», возврат — «актив → кошелёк»;
- другая валюта — валютный перевод в две ноги через «Transfer» по курсу на дату
  операции, как `TransactionActivity.saveTransfer` (связка `LEG`); нет курса — операция
  пропускается и считается, пользователь видит «Не перенесено операций: N — нет курса
  на дату»; уже связанная разновалютная операция тоже пропускается;
- шаги шаблонов операций с кошельком в валюте актива перенацеливаются на актив,
  разновалютные остаются;
- категория без оставшихся операций уходит в архив.

Делает это **клиент**, а не миграция на сервере: офлайн-устройство с неотправленными
операциями на старую категорию после серверной миграции привезло бы их обратно.
Изменения уходят ближайшим синком как обычные правки операций.

## Долги на экранах

openspec `debts`. Займ — кошелёк с `account_debt` (см. «Долги: контрагенты и займы»).

- **Пометка существующего кошелька** — флажок «Заём» на карточке кошелька
  (`AccountItemActivity` + `DebtFields`, `view_debt_fields.xml`): контрагент, срок,
  комментарий. Контрагент по умолчанию — имя кошелька без хвоста « · <ISO>»
  (`WalletDbCRUD.SuggestCounterpartyName`); новый пишется в базу только по «Сохранить».
  С «Капитальным активом» взаимоисключающий: пока отмечен один, флажок другого скрыт.
- **Ввод займа** — над статьями в `AccountPickerActivity` (`cDebtActions`, его ставит
  только верхний слот формы операции) три кнопки «Дать в долг» / «Взять в долг» /
  «Вернуть». `DebtPickFlow`: контрагент → заём (или «Новый заём» в валюте кошелька формы)
  → пикер возвращает кошелёк займа и `cDebtDirection`; `TransactionActivity.applyDebtPick`
  делает операцию переводом в нужную сторону. Сумма, дата, разновалютная нога — обычной
  формой. Направление и переплата — `DebtDirection` (без Android, покрыт JUnit);
  `askOverpay` спрашивает перед сохранением новой операции.
- **Займы в выборе кошелька** скрыты для новой операции (`cHideDebts`), при правке видны;
  выписка банка займ кошельком не предлагает.
- **Подпись в ленте** — `WalletDbLoader.AttachDebtLabels` после загрузки ленты: все
  проводки займов одним проходом (`DebtLabels.compute`, остаток до проводки), подпись и
  имя контрагента — полями `OperationItem.DebtLabel`/`DebtCounterparty`; у валютного
  перевода — со второй ноги. В базе не хранится.
- **Экран «Долги»** (`DebtsActivity`, из «Ещё»): итоги `GenerateDebtsToDate`, группировка
  `DebtsList` (по контрагенту, по модулю остатка, просрочка; архивные займы за чипом
  «Показывать архивные», нулевой заём без архива виден с пометкой «закрыт»; направление по
  знаку остатка; поиск по имени контрагента; раскладка — «Раскладка экранов-справочников»). Итоги от фильтров не зависят — их считает отдельный запрос.
  Остатки — на сегодня, не на конец периода. Тап по займу — «Вернуть» (форма-перевод с
  суммой остатка), «Простить» (`WalletDbCRUD.ForgiveDebt`, обычная категория «Списание
  долгов»), «Карточка займа»; у закрытого займа единственный пункт не показывается —
  карточка открывается сразу. Операции займа — кнопка-фильтр в самой карточке займа.
  Займы и остатки грузит `DebtsActivity.loadLoans` — им же пользуется карточка контрагента.
- **Экран «Контрагенты»** (`CounterpartiesActivity`, с «Долгов»): создание, поиск по имени;
  «Из контактов» — системный `ACTION_PICK` без `READ_CONTACTS`, lookup-key в локальной
  `counterparty_contact`. Тап по строке открывает карточку контрагента без меню.
  Выбор контрагента в `DebtPickFlow` — `SearchableListDialog` с тем же поиском.
- **Карточка контрагента** (`CounterpartyCardActivity`, openspec `counterparty-card`): иконка
  (`IconPickerActivity`, `IconType.CATEGORY`; в `counterparty.icon_uuid` пишется uuid иконки,
  перевод `_id` → uuid — `WalletDbCRUD.SetCounterpartyIcon`), имя (дубль — отказ, прежнее
  остаётся) и комментарий (сохраняются в `onPause`), блок контакта (привязать / сменить /
  отвязать / открыть: `ACTION_PICK`, ключ локальный, имя контакта не читается — нет
  `READ_CONTACTS`), итог и список займов контрагента (`DebtsList.groupFor`: архивные займы
  в списке с пометкой и в итоге), «В архив» и «Удалить» (только без займов). Тап по займу
  открывает карточку долга-кошелька (`AccountItemActivity`), а её кнопка-фильтр — ленту
  операций этого займа. Всё локально, без сети.
- **Карточка периода** — «Мне должны», «Я должен», «Долги: изменение» и «Всего с
  капиталом и долгами» в деталях строки «Прочее» (`BaseTabActivity.refreshOtherSection`,
  `SummaryOther`); таб «Кошельки» — секция «Долги» без нулевых займов.

### Флаг архива и авто-архив займа

openspec `wallets-filter-and-debt-autoarchive`. Флаг `account.is_archived` — **только для
показа**: архивный кошелёк скрыт в списках (таб «Кошельки», справочник «Кошельки и
категории», экран «Долги»), пока не включён переключатель «Показывать архивные», но входит
во все итоги, суммы секций, карточку периода и отчёты. Переключатели, чипы секций
(`WalletSections`: отбор секций и строк, суммы — по всем строкам, показ — по видимым),
чипы направления и строки поиска — поля экрана: сбрасываются при каждом создании экрана,
в `AppSettings` и общий фильтр шапки (`PeriodFilterState`) не пишутся. Поиск по имени —
`AccountNames.matchesSearch`: подстрока как текст (без `regex`), без регистра, «ё» = «е».

Авто-архив погашенного займа — `DebtAutoArchive`: вызывающий берёт снимок `begin(db)` (какие
живые неархивные займы сейчас с ненулевым остатком, с точностью валюты), пишет операции
сценария целиком, затем `finish(db)` ставит `is_archived = 1` тем из них, чей остаток стал
нулевым. Это переход «≠ 0 → 0», а не состояние: ноль с самого начала, промежуточный ноль
внутри сценария и вручную разархивированный заём не архивируются; автоматического
разархивирования нет. Флаг пишется обычным `UPDATE account` — dirty поднимает триггер, и
правка уходит синком как любая другая. Вызывается внутри транзакции записи из
`TransactionActivity` (сохранение, правка, удаление), `WalletDbCRUD.ForgiveDebt`,
`OperationTemplatesDb.apply` и `generateDue`, `StatementImportActivity` (пачка выписки). Не
вызывается из `WalletImportData` (восстановление из файла несёт свои флаги) и `SyncEngine`
(флаг приходит с сервера). Забытый сценарий безопасен: заём остаётся неархивным и виден
как «закрыт». Новая выдача тому же контрагенту всегда создаёт новый кошелёк
(`CreateDebtWallet`: «Вася · USD · 2»), архивный заём не переиспользуется.
- Кэш контрагентов отдельно не держится: экраны читают `LoadCounterparties` при показе,
  займы — из `Singleton`-кэша счетов (`DebtInfo`), который перечитывается после записи.

## Экран «ИИ»

Открывается кнопкой «Записать трату» в «Спросить» и через «Поделиться».

Трата своими словами через wallet-ai (`/api/ai/*`, контракт — `wallet-ai/openapi.yaml`).
Поведение — spec `openspec/specs/ai-expense-entry` (change `add-ai-client`,
правка в окне операции — `ai-expense-in-operation-window`).

```mermaid
flowchart LR
    T["Текст<br/>поле · голос · «Поделиться»"] --> S["SyncRunner.runOnceShared<br/>до 10 с"]
    S --> J["AiApiClient<br/>createJob → getJob?wait=25"]
    J --> R["OperationPrefill<br/>DraftReconciler: uuid → локальный account"]
    R -->|все счета на телефоне| W["TransactionActivity<br/>«Новая операция» + подсказка"]
    R -->|счёт пропал| P["Блок ошибки<br/>синк и повтор / открыть операцию"]
    P --> W
    W --> D["«Записано: …»<br/>+ фоновый синк"]
```

| Класс | Ответственность |
| --- | --- |
| `Activities/AiActivity` | Экран: ввод, ожидание, блок ошибки «пропал», результат окна операции. Приём `ACTION_SEND` `text/plain` |
| `sync/AiApiClient` | Транспорт: status, jobs; свой `readTimeout` дольше long-poll |
| `ai/ParseExpenseResult` | Разбор `ParseExpenseResult` из ответа задания |
| `ai/DraftReconciler` | Сверка uuid черновика с телефоном: есть / нет / удалён / в архиве |
| `ai/OperationPrefill` | Поля окна операции из черновика: живые счета, кандидаты для пикеров, подсказка |
| `ai/AiTexts` | Тексты ошибок и деталей — дословно из спеки, под юнит-тестом |

Почему синк перед разбором: resolver wallet-ai выбирает кошелёк и категорию по
справочнику **сервера** (wallet-report), а записывать можно только на строку,
которая есть в локальной базе. Push отдаёт серверу то, что создано на телефоне,
pull приносит созданное в вебе и боте. Если uuid из черновика локально всё равно
не нашёлся, окно не открывается сразу: экран «ИИ» показывает блок ошибки.

Правка и запись — в обычном окне операции, отдельной карточки нет. Окно
принимает от экрана «ИИ»:

| Extra `TransactionActivity` | Что |
| --- | --- |
| `cHint` | строка «Подсказка ИИ: …» над полями (исходный текст, вопросы resolver, `notes`) |
| `cPriorityWalletIds`, `cPriorityCategoryIds` | `int[]` `_id` кандидатов resolver; окно передаёт их пикеру как `AccountPickerActivity.cPriorityIds` — первыми при любой сортировке |
| `cOpUuid` | uuid новой операции (экран «Выписка»: `row_id` строки). Живая операция с ним есть — окно открывается как «Изменение операции» этой операции; удалённая — «Сохранить» восстанавливает ту же строку. У перевода uuid получает главная проводка, вторая нога и комиссия — свои |
| `cAmountWallet` | `_id` кошелька, в валюте которого дана `cAmount` (перевод из выписки — кошелёк выписки). Стал получателем разновалютного перевода — сумма переходит в поле получателя, списание вводит пользователь; вернулся на сторону списания — сумма возвращается |
| результат `cSavedOperationId` | `_id` главной проводки после «Сохранить»; у удаления его нет |

По `cSavedOperationId` экран «ИИ» строит «Записано: …» из сохранённой операции
(пользователь мог сменить сумму, счета, вид). Закрыли окно без сохранения —
черновик остаётся («Открыть снова» без нового запроса к ИИ), он же переживает
пересоздание экрана через `onSaveInstanceState`.

`default_wallet_uuid` — `AppSettings.getAiLastWalletUuid`, серверное написание
uuid (с дефисами): локально встречаются uuid без дефисов (`LocalUuid.find`).

Сеть — на голом `new Thread`; поздний ответ отменённого разбора отсекает счётчик
`generation`. В logcat — только id задания, статусы и длительности.

## Экран «Спросить»

Вопросы о кошельке своими словами: задание `chat` wallet-ai, данные модель берёт через
wallet-mcp. Поведение — change `add-ai-chat`. Чат только читает: операции из него не
создаются. Это вход во все функции ИИ — «Записать трату» и «Импорт выписки» открываются
отсюда кнопками.

| Класс | Ответственность |
| --- | --- |
| `Activities/MoreActivity` | «ИИ» открывает «Спросить», если `GET /api/ai/status` объявил `chat`, иначе — разбор траты (`AiActivity`). Читатель видит пункт только с `chat` |
| `Activities/ChatActivity` | Лента, поле, микрофон, «Новый диалог», кнопки других функций (читателю скрыты). Подписан на `ChatSession` между `onStart` и `onStop`, перерисовка не чаще раза в 100 мс |
| `ai/ChatSession` | Диалог в памяти процесса: лента, `conversation_id`, ожидание, сбои. Уход с экрана задание не отменяет |
| `sync/AiApiClient` | `createChatJob`, `chatEvents` (поток, `Last-Event-ID`), `getChatJob` (итог, long-poll) |

Порядок одного вопроса: синк, если есть неотправленное → задание → поток событий → итог
через `GET /api/ai/jobs/{id}`. Поток только показывает ход ответа. Нет потока, три обрыва
подряд или сеть пропала — `ChatSession` ждёт само задание до 150 с, затем снимает его.

Лента и `conversation_id` на диск не пишутся; их стирают «Новый диалог», вход другим
аккаунтом (`SyncLinkActivity`) и смена кошелька (`SyncEngine`). Истёкшая сессия диалог не
стирает. Тексты сбоев хранятся ресурсами, поэтому следуют языку приложения. В logcat —
только id и статусы заданий. Тесты: `ChatSessionTest`, `AiApiClientChatTest`, `ChatScreenTest`.

## Экран «Вопрос по приложению»

Справочный помощник: пользователь спрашивает, как устроено приложение, и получает ответ
по OpenSpec-описанию с названиями разделов-источников. Ходит в необязательный сервис
wallet-docs через гейтвей (`/api/docs/*`, контракт — `wallet-docs/openapi.yaml`).
Поведение — change `docs-assistant`. Диалога нет: один вопрос — один ответ, вопросы и
ответы не хранятся. Клиент не говорит, кто он: `platform` и роль сервер берёт из токена
(аудитория `wallet-docs` выдаётся google-auth).

| Класс | Ответственность |
| --- | --- |
| `Activities/MoreActivity` | Пункт «Вопрос по приложению» скрыт, пока `GET /api/docs/status` не ответит `200`; проверка в фоне при `onResume`, результат держится в памяти экрана. Без входа, без сети, при `401`/`404`/`502` — пункта нет, без сообщений |
| `Activities/DocsAssistantActivity` | Экран: поле до 1000 символов, «Спросить» (недоступна при пустом поле и пока идёт запрос), «Ищу ответ…» до первого куска, затем текст по мере генерации (показ не чаще раза в 100 мс, экран сам не прокручивается) и в конце строка «Источники». Обрыв убирает незаконченный текст. Закрытие экрана обрывает запрос (`DocsApiClient.cancel()`), и сервер прекращает генерацию. Поворот не пересоздаёт экран (`configChanges`) и сохраняет вопрос и ответ; закрытие стирает |
| `sync/DocsApiClient` | `status()` (код ответа), `ask(question, onDelta)` — просит поток (`Accept: text/event-stream`), куски отдаёт в `onDelta`, итог (`answer` + `sources`) возвращает; ответ `application/json` понимает тоже; `cancel()`; `classify()` — класс ошибки; `readTimeout` 60 с, у потока — между кусками |
| `sync/SseReader` | Разбор `text/event-stream` из `BufferedSource` OkHttp: `next()` — событие (`id`, `type`, `data`) или `null` в конце потока. Без Android-классов |

Ошибки (под полем, вопрос остаётся, повтор — тем же нажатием): сеть — «Нет сети.
Попробуйте позже.»; `404`/`502`/`503` — «Сервис ответов недоступен»; `401` или нет
сессии — «Войдите заново»; `400` — текст ошибки сервиса. Текст ответа приходит на языке
документации и не переводится; подписи экрана — из ресурсов (ru/en). В logcat вопросы и
ответы не пишутся. Тесты: `DocsApiClientTest`, `DocsApiClientStreamTest`, `SseReaderTest`,
`DocsAssistantScreenTest`.

## Экран «Выписка»

Импорт банковской выписки через wallet-ai (`/api/ai/imports*`, контракт —
`wallet-ai/openapi.yaml`). Поведение — change `add-ai-statement-import`, спеки
`ai-statement-import` и `operation-identity`. Задача ИИ — разобрать выписку и
предложить категории; дубли ищет телефон по своим операциям, серверные группы
дублей (`exists`, `imported`, `possible_duplicate`) не используются.

```mermaid
flowchart LR
    F["Файл<br/>выбор · «Поделиться»"] --> S["SyncRunner.runOnceShared"]
    S --> C["createImport<br/>base64 в JSON"]
    C --> P["getImport каждые 3 с<br/>только пока экран открыт"]
    P --> L["Список строк<br/>StatementRowState + StatementDuplicates"]
    L -->|тап| W["TransactionActivity<br/>cOpUuid = row_id"]
    L -->|«Записать готовые»| B["InsertOperationWithUuid<br/>одной транзакцией"]
    W --> M["PATCH категории или перевода · /committed<br/>+ фоновый синк"]
    B --> M
```

| Класс | Ответственность |
| --- | --- |
| `Activities/StatementImportActivity` | Экран: файл и кошелёк, загрузка, ожидание, список, запись по одной и пачкой. Приём `ACTION_SEND` с `EXTRA_STREAM` (PDF, CSV, текст); текст без файла уходит на экран «ИИ» |
| `sync/AiApiClient` | `createImport`, `listImports`, `getImport`, `patchImportRowCategory`, `patchImportRowTransfer`, `patchImportRowDecision`, `commitImportRows`; `HttpError.importId` у 429 `import_in_progress` |
| `ai/StatementImport` | Импорт и строки из ответа; незнакомые статусы, группы и поля не ломают разбор |
| `ai/StatementDuplicates` | Дубль по полям: тот же кошелёк, та же сумма, дата ±1 день, не из этого импорта; один к одному, ближайший по дате. Перевод ищется на стороне его направления, через мост — по своей проводке |
| `ai/StatementTransfers` | Второй кошелёк строки на телефоне, совпадение валют, разбор записанного перевода: второй кошелёк и направление для сервера |
| `ai/StatementRowState` | Состояние строки по порядку: «Добавлена», «Пропускается всегда», «Не для записи», «Проверить», «Похоже, уже есть», «Нужна категория» / «Укажите, откуда и куда», «Ждёт»; отбор «готовых» |
| `ai/AiTexts` | Тексты экрана — дословно из спеки, под юнит-тестом |

**Строка и операция связаны через `row_id`.** Операция из строки сохраняется с
`uuid = row_id`. Отдельного флага «добавлено» нет: строка добавлена, если на
телефоне есть живая операция с этим uuid (`WalletDbCRUD.FindOperationByUuid`).
Удалили операцию — строка снова «Ждёт». `row_id` не зависит от промпта, суммы и
даты, а `op_uuid` сервера — зависит, поэтому клиент на него не опирается.
Повторную загрузку той же выписки (новые `row_id`) ловит проверка дублей по
полям.

**Строки на телефоне не хранятся.** Список каждый раз берётся с сервера
(`GET /api/ai/imports/{id}`), перед первым показом за открытие экрана — синк,
чтобы проверка дублей видела операции из веба и бота. Незавершённый (или
готовый, но не записанный) импорт после перезапуска находится через
`GET /api/ai/imports`. Без сети список не открывается; уже открытый остаётся
рабочим — запись идёт в базу телефона.

**Отметка на сервере.** После записи строки: категория, если она отличается от
серверной, — `PATCH rows` (только `category_uuid`: сервер выучит правило
продавца и проставит категорию похожим строкам), затем `POST /committed` и
фоновый `SyncRunner.runOnce`. Сумма и дата на сервер не уходят. Не прошла
отметка (нет сети) — строка «Добавлена» с `committed: false` дошлётся в
`/committed` при следующем открытии списка.

Записываются расходы «кошелёк выписки → категория» и переводы между кошельками,
дата — день строки в 12:00, комментарий — описание (продавец). Доходы и незнакомые
группы сервера — «не для записи».

**Переводы** (`statement-transfers`). Второй кошелёк и направление выбирают в окне
операции; после записи они уходят в `PATCH rows` (`counter_wallet_uuid`, `flow`), и
сервер подставляет кошелёк похожим строкам. Перевод в пачку попадает, когда кошелёк и
направление известны, а валюта та же: второй суммы в выписке нет. Тип операции в окне
сменили — правило не отправляется.

**«Всегда пропускать»** — `decision: ignore` в `PATCH rows`, «Вернуть» — `include`.
Правило хранит сервер, без сети действие не выполняется; список и удаление правил —
на вебе.

## Ввод чисел: клавиатура-калькулятор

Правило проекта (спека `numeric-input`): числа вводит **наш калькулятор**, а не системная
цифровая клавиатура.

- Раскладка — `view_keypad.xml`; поля к ней привязывает `KeypadTargets` (`bind` отключает
  системную клавиатуру у поля, тап переключает цель), выражения и точность — `AmountExpression`
  (`parse`, `applyKey`, `applyDecimalFilter`). Окно операции делает то же в `TransactionForm`.
- Клавиши раскладки зовут `onKeypadKey` / `SaveClick` **у контекста раскладки**. В активности это
  её методы; в диалоге раскладку раздувают через `KeypadHostContext` (`LayoutInflater.cloneInContext`),
  пример — `RevaluationDialog`.
- Если на экране есть текстовое поле (название, комментарий) и системная клавиатура закрывает
  калькулятор с «Сохранить», «Сохранить» показывается кнопкой поверх поля текста
  (`buttonSaveFloating`, стиль `KeypadSaveFloating`; решает `updateKeypadVisibility`). Так
  устроены окно операции и форма шаблона.
- Ловушка: `AmountExpression.commit` превращает «5-10» в «-5.00», а `parse` читает ведущий минус
  как мусор и даёт 0. Где отрицательное значение важно (оценка актива), читайте `parse` по
  выражению, не вызывая `commit`.
- Ещё на системной цифровой клавиатуре (переводятся по одному): «Фильтр» (4 поля сумм),
  диалог курса, новая валютная пара (точность), форма валюты (точность), сумма в «Долгах».
  Новые и изменяемые экраны — только на калькуляторе.

## Известные шероховатости

Это не задачи, а места, где поведение расходится с ожидаемым по имени.

- `AccountList.getIncomeAccounts()` возвращает **все** счёта без фильтрации. В схеме
  нет разделения на доходные и расходные категории — только операционные и нет.
  Вкладка «доходы» показывает всё.
- `Singleton` держит `SQLiteDatabase` на весь процесс, при этом часть экранов
  открывает свои соединения через `new WalletDbHelper(...)` и закрывает их в `finally`.
  Две модели работы с соединением сосуществуют.
- `MainActivity.transactions` — `public static OperationList`. Список операций живёт
  вне `Singleton` и вне жизненного цикла активности.
- Проект на Support Library 28. Пакеты `android.support.*`, миграция на AndroidX
  не выполнялась; `android.arch.lifecycle` тоже доandroidx-овский.
- `package` объявлен в `AndroidManifest.xml`, а не через `namespace` в Gradle —
  AGP предупреждает о deprecation.
- Строки интерфейса частью в `strings.xml`, частью захардкожены в активностях.
