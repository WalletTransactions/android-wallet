# Proposal

## Why
Экран «Вопрос по приложению» показывает «Ищу ответ…», пока модель не допишет ответ целиком. wallet-docs научится отдавать его потоком (change `docs-answer-stream` в wallet-docs), приложение должно показывать текст по мере генерации.

## What Changes
- Экран просит ответ потоком и показывает текст частями, «Источники» — в конце.
- Закрытие экрана прерывает запрос.
- Если сервер ответил целиком, экран работает как раньше.

## Capabilities

### New Capabilities

### Modified Capabilities
- `docs-assistant`: «Вопрос и ответ» — «Ищу ответ…» до первого куска; добавляется показ ответа по мере генерации.

## Impact
- `sync/DocsApiClient.kt`, `Activities/DocsAssistantActivity.kt`, новый разбор SSE в `sync/`, `docs/ARCHITECTURE.md`. Новых зависимостей нет.
- Нужны wallet-docs `docs-answer-stream` и wallet-gateway `proxy-post-sse-stream`; без них ответ придёт целиком.
- Разбор SSE использует и change `add-ai-chat`; этот change делается первым.
