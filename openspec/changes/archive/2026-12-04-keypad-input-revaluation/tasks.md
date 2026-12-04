# Tasks

## 1. Калькулятор в диалоге «Переоценка»

- [x] 1.1 Добавить публичный `KeypadHostContext` в `KeypadTargets.kt` и юнит-тест Robolectric: раскладка `view_keypad`, раздутая с этим контекстом, передаёт тап по клавише и по «Сохранить» (`bash gradlew testProdDebugUnitTest --tests '*KeypadHostContext*'` проходит)
- [x] 1.2 Переделать `dialog_revaluation.xml` и `RevaluationDialog` на калькулятор: поле оценки — цель `KeypadTargets` с фильтром знаков по валюте актива, `view_keypad` с клавишей «Сохранить», без кнопок «Сохранить» / «Отмена», окно прижато вниз; значение — через `AmountExpression.parse`; удалить ставшие ненужными строки `revaluation_cancel` / `revaluation_save` (RU и EN); сборка проходит, `ci/check_hardcoded_text.sh` чистый
- [x] 1.3 Обновить `CapitalAssetsScreensTest` и `CapitalAssetsRecalcTest` под клавишу «Сохранить» калькулятора и добавить тесты диалога: системная клавиатура для поля не поднимается, оценка выражением, пустое и отрицательное значение не пишут операцию, «Назад» закрывает без записи; весь набор `bash gradlew testProdDebugUnitTest` зелёный

## 2. Правило в проекте

- [x] 2.1 Записать правило в `openspec/config.yaml` (контекст, правила для `design` и `tasks`) и в `docs/ARCHITECTURE.md` (раздел про ввод чисел и «Сохранить» над текстовым полем); `openspec validate keypad-input-revaluation --strict` проходит
- [ ] 2.2 Ручная проверка на Huawei P20 Pro (qa-сборка), RU и EN, узкий экран: «Переоценить» на карточке актива — набор оценки и выражения, строка «Сейчас … Разница …», «Сохранить» клавишей, «Назад» без записи
