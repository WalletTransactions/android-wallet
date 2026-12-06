# Tasks

Сборка и тесты — `bash gradlew testProdDebugUnitTest testQaDebugUnitTest` (корневой `testDebugUnitTest` не запускает тесты приложения). Проверка на устройстве — Huawei P20 Pro (основной), сборка `qa` на test-контуре, обе локали (русский и английский), узкий экран.

## 1. wallet-api: роль в ответе загрузки (другой репозиторий)

- [ ] 1.1 В `GET /sync/pull` добавить `ledger.role` (`owner|member|reader`, из `ctx->role`); `openapi.yaml` (схема ответа, описание), `README.md`, интеграционный тест: читатель, участник и владелец получают свою роль. Проверка: тест зелёный, `GET /openapi.yaml` разбирается, `ctest` проходит
- [ ] 1.2 PR в wallet-api, rc-тег, выкат на test. Проверка: `curl` pull под читателем возвращает `"role":"reader"`, под владельцем — `"owner"`

## 2. Роль и проход синка

- [ ] 2.1 `AppSettings`: хранение роли рядом с `syncLedgerId` (`isReader`, запись, сброс в тех же местах, что `syncLedgerId`); `SyncEngine.pullAll` читает `ledger.role` и запоминает; нет поля — ничего не пишет. Проверка: юнит-тест — роль пришла / не пришла / кошелёк сменился (сброс, новая роль берётся из того же ответа) / нет сети (роль остаётся)
- [ ] 2.2 `SyncRunner.runSteps`: для читателя шаг отправки заменён строкой журнала «Только просмотр: не отправлено изменений — N» (при N > 0), загрузка выполняется; то же в ветке подключения. Строки в `strings_sync.xml` (RU/EN). Проверка: `SyncRunnerTest` — проход читателя не вызывает `push`, вызывает `pull`, исход «успешно»; журнал с N
- [ ] 2.3 `SyncEngine.pushDirtyRounds`: `403 reader_cannot_write` запоминает роль, пишет ту же строку журнала и возвращает управление без исключения; другой `403` — по-прежнему `PushRejectedException`. Проверка: юнит-тесты (по образцу `SyncEngineMissingReferenceTest`) — `reader_cannot_write` → загрузка выполняется, диалога нет; `403` с другим `error` → ошибка «Сервер отклонил часть изменений — HTTP 403: …»
- [ ] 2.4 Возврат роли: роль «участник» после «читатель» → неотправленные строки уходят обычным проходом, журнал без строки «Только просмотр». Проверка: юнит-тест на последовательность двух проходов

## 3. Интерфейс: запись недоступна

- [ ] 3.1 Хелпер `ReadOnlyMode` (`isActive`, короткое уведомление, скрытие вида) и строка режима вверху «Ещё»; строки RU/EN. Проверка: юнит-тест хелпера; на устройстве строка видна, на английской локали и узком экране не обрезается
- [ ] 3.2 Операции: «+» нижней панели (`BottomNav`), `TransactionActivity`/`TransactionForm`, `OperationMenu` («Изменить», «Дублировать», «Удалить», «Добавить в шаблон»), `OperationDeletion`. Проверка: читатель в «Операции» — только просмотр; участник — всё как раньше (устройство)
- [ ] 3.3 Кошельки и статьи: `AddWalletActivity`, `AddCategoryActivity`, `AccountActivity`, `AccountItemActivity`, `BalanceAdjustDialog`, `RevaluationDialog`, `ArchiveWriteOffDialog`, `AssetFields`. Проверка: на устройстве кнопки записи скрыты, просмотр работает
- [ ] 3.4 Справочник валют: `CurrencyFormActivity`, `CurrencyPairListActivity`, `CurrencyPairDetailActivity`, `CurrencyPairRateListActivity`, `RateEditDialog`, `RateClearDialog`, `CurrencyRouteListActivity` («+ Создать валюту», «Новая валютная пара»). Проверка: список виден, создание и правка недоступны
- [ ] 3.5 Шаблоны, контрагенты, займы: `OperationTemplateActivity`, `OperationTemplateListActivity`, `OperationTemplateRunActivity`, `CounterpartiesActivity`, `CounterpartyCardActivity`, `DebtsActivity`, `DebtFields`, `DebtPickFlow` («Вернуть», «Простить»). Проверка: просмотр работает, запись недоступна
- [ ] 3.6 Импорт, сброс, ИИ: `ImportActivity`, `StatementImportActivity`, `AiActivity`, `ResetDataActivity`, подтверждение черновика ИИ. Проверка: недоступны или честно отказывают сообщением режима; экспорт и фильтр работают
- [ ] 3.7 Фон: `RecurringWorker` и шаг повторяющихся операций в `SyncWorker` для читателя не заводят строки и не вызывают `NewOperationsNotifier`; расписания не удаляются. Проверка: юнит-тест — срок повтора наступил, читатель: строк нет; после возврата роли — работает

## 4. Приёмка

- [ ] 4.1 `bash gradlew testProdDebugUnitTest testQaDebugUnitTest` проходит целиком; проверка жёстко заданных текстов в CI (`hardcoded-text`) зелёная
- [ ] 4.2 На test с Huawei P20 Pro: владелец (`claude-web-test`) приглашает читателя, телефон входит под ним. Проверка: данные владельца приходят, проход «успешно», строка «Только просмотр» на «Ещё», кнопок записи нет (русский и английский); после смены роли читателя на участника в вебе и синхронизации запись возвращается
- [ ] 4.3 Роль понижена при неотправленных правках на телефоне: правка существующей строки перезаписывается загрузкой, новая остаётся неотправленной, журнал показывает «Только просмотр: не отправлено изменений — 1», диалога ошибки нет. Проверка: сценарий пройден на устройстве, результат записан здесь

## Workflow follow-up

- Архивировать change после слияния PR и приёмки (`/opsx:archive`): спеки `reader-read-only-mode`, `sync-run`, `sync-data-exchange` синхронизируются в `openspec/specs/`.
- wallet-api: `ledger.role` описать в его OpenSpec-спеке загрузки при архивации тамошнего изменения.
