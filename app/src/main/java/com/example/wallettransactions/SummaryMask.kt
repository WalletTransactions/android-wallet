package com.example.wallettransactions

/**
 * Скрытие карточки итогов (openspec hide-summary-amounts). Чистая логика без Android:
 * когда вместо карточки показывается тонкая полоса «Показать суммы». Саму видимость
 * переключает `BaseTabActivity.applySummaryVisibility`.
 */
object SummaryMask {

    /**
     * Свёрнута ли карточка сейчас: настройка включена и пользователь не раскрыл её на этом
     * экране. Раскрытие настройку не меняет, поэтому оба аргумента приходят отдельно.
     */
    @JvmStatic
    fun isCollapsed(settingOn: Boolean, revealed: Boolean): Boolean = settingOn && !revealed
}
