# Tasks

## 1. Вёрстка строки заголовка секции

- [x] 1.1 В `res/layout/content_report_body.xml` заменить одиночные `captionExpanses` / `captionIncomes` строками заголовка (`rowExpansesHeader` / `rowIncomesHeader`, горизонтальный `LinearLayout`): подпись с прежним id, стилем и весом 1 (`maxLines=1`, `ellipsize=end`), справа новый `TextView` `captionExpansesTotal` / `captionIncomesTotal` (12sp bold, `wrap_content`); отступы и `marginBottom` перенести на строку. Проверка: `bash gradlew :app:assembleProdDebug` собирается, экран открывается без падений.
- [x] 1.2 Повторить то же в `res/layout-sw480dp-land/content_report_body.xml` в колонках `reportColumnExpanses` / `reportColumnIncomes`, те же id. Проверка: сборка проходит; тест на альбомный вариант (п. 2.3) находит оба итога.

## 2. Логика в ReportActivity и тесты

- [x] 2.1 В `ReportActivity.reloadTabData()` после построения отчётов вывести итоги: `AdapterUtils.setAmountText(captionExpansesTotal, reportExpanse.total, currencyEq, Operation.expanse)` и то же для доходов с `Operation.deposit`; `setSectionVisible` перевести на id строки заголовка, чтобы подпись, итог и карточка скрывались вместе. Проверка: тест 2.2 проходит.
- [x] 2.2 Robolectric-тест экрана «Отчёты» (рядом с `SummaryMaskTest`/`TabletColumnsTest`): (а) итог расходов равен сумме строк; (б) с фильтром по одному кошельку итог сужается, а плитка `expenseSum` карточки — нет; (в) строка без курса даёт «~?»; (г) пустая секция скрывает строку заголовка и карточку. Проверка: `bash gradlew :app:testProdDebugUnitTest --tests '*Report*'` зелёный (корневой `testDebugUnitTest` тесты приложения не запускает).
- [x] 2.3 Тест: при включённой «Скрывать суммы итогов» карточка свёрнута, а `captionExpansesTotal` / `captionIncomesTotal` остаются `VISIBLE`; то же в альбомной конфигурации (`sw480dp-land`). Проверка: тест зелёный.

## 3. Спека и ручная проверка

- [x] 3.1 Убедиться, что дельта `specs/reports/spec.md` проходит `~/.npm-global/bin/openspec validate reports-table-totals --strict`. Проверка: команда без ошибок.
- [x] 3.2 Ручная проверка на Huawei P20 Pro (WCR0218713001466): итоги видны справа от подписей; фильтр по кошельку меняет итоги таблиц, но не карточку; расход красный с минусом, доход зелёный; строка без курса — «~?»; секция без строк скрыта целиком; «Скрывать суммы итогов» итоги не прячет. Проверить в RU и в EN на узкой ширине — подпись не наезжает на итог. Проверка: чек-лист пройден, скриншоты RU и EN приложены к PR.
- [x] 3.3 Если планшет/эмулятор sw480dp-land доступен — проверить альбомный вариант (итог в каждой колонке). Проверка: итоги видны в обеих колонках.

## Workflow follow-up

- Архивировать change после слияния PR; `reports` в основной спеке получит два новых требования.
