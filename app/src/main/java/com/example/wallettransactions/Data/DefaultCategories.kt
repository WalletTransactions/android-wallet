package com.example.wallettransactions.Data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.example.wallettransactions.AppSettings
import com.example.wallettransactions.DataItems.Accounts.AccountItem
import com.example.wallettransactions.DataItems.Accounts.AccountList
import com.example.wallettransactions.DataItems.Accounts.CategoryKindFilter
import com.example.wallettransactions.DefaultCategoryRole
import com.example.wallettransactions.Singleton
import java.util.Locale

/**
 * Категории по умолчанию (openspec commission-default-category): выбранная в «Настройках»
 * категория подставляется в операцию. Нет выбора, либо категория удалена, заархивирована или
 * не подходит по виду, — подставляется `null`, то есть ничего: категорию выбирают в самой
 * операции. Сохранённый uuid при этом не стирается, поэтому возврат из архива снова включает
 * выбор.
 *
 * Хранится нормализованный uuid (локально он бывает и с дефисами, и без), а не `_id`.
 */
object DefaultCategories {

    /** uuid в сравнимом виде: строчные буквы, без дефисов. */
    @JvmStatic
    fun normalize(uuid: String): String = uuid.lowercase(Locale.ROOT).replace("-", "")

    /** Нормализованный uuid строки справочника или `null`. */
    @JvmStatic
    fun uuidOf(db: SQLiteDatabase, accountId: Int): String? {
        val c = db.rawQuery("SELECT uuid FROM account WHERE _id=? LIMIT 1", arrayOf(accountId.toString()))
        try {
            if (!c.moveToFirst() || c.isNull(0)) return null
            return normalize(c.getString(0))
        } finally {
            c.close()
        }
    }

    /** `_id` живой строки справочника по нормализованному uuid или `null`. */
    @JvmStatic
    fun idOf(db: SQLiteDatabase, uuid: String): Int? {
        val c = db.rawQuery(
            "SELECT _id FROM account WHERE lower(replace(uuid,'-',''))=? AND deleted_at IS NULL LIMIT 1",
            arrayOf(normalize(uuid)))
        try {
            return if (c.moveToFirst()) c.getInt(0) else null
        } finally {
            c.close()
        }
    }

    /**
     * Годится ли категория для роли: обычная категория (не кошелёк), не в архиве, не
     * «Перевод» и «Переоценка», подходит по виду; системные категории — только «Комиссия за
     * перевод» и только для комиссии.
     */
    @JvmStatic
    fun isAcceptable(item: AccountItem, role: DefaultCategoryRole): Boolean {
        if (item.isOperatingAccount || item.isArchived) return false
        if (item.isSystem) {
            if (!(role.allowSystemCommission && item.isSystemCommission)) return false
        }
        return CategoryKindFilter.isVisible(item.categoryKind, role.kind, false)
    }

    /** Категория по умолчанию для роли или `null`, если подставлять нечего. */
    @JvmStatic
    fun resolve(db: SQLiteDatabase, accounts: AccountList, role: DefaultCategoryRole, storedUuid: String?): AccountItem? {
        if (storedUuid.isNullOrEmpty()) return null
        val id = idOf(db, storedUuid) ?: return null
        val item = accounts.getAccountById(id) ?: return null
        return if (isAcceptable(item, role)) item else null
    }

    /** То же по настройкам и справочнику приложения. */
    @JvmStatic
    fun resolve(ctx: Context, role: DefaultCategoryRole): AccountItem? =
        resolve(Singleton.instance.getReadableDatabase(ctx), Singleton.instance.getAccounts(ctx),
            role, AppSettings.getDefaultCategoryUuid(ctx, role))

    /**
     * Комиссия перевода больше нуля без категории не пишется: запасной системной категории
     * нет, пользователь выбирает её сам или задаёт в «Настройках». Выключенная комиссия и
     * комиссия 0 категорию не требуют.
     */
    @JvmStatic
    fun commissionNeedsCategory(isTransfer: Boolean, enabled: Boolean, amount: Double, hasCategory: Boolean): Boolean =
        isTransfer && enabled && amount > 0 && !hasCategory

    /** Запомнить выбор; `null` — сбросить («Не подставлять»). */
    @JvmStatic
    fun select(ctx: Context, role: DefaultCategoryRole, accountId: Int?) {
        val uuid = if (accountId == null) null
            else uuidOf(Singleton.instance.getReadableDatabase(ctx), accountId)
        AppSettings.setDefaultCategoryUuid(ctx, role, uuid)
    }
}
