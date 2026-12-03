package com.example.wallettransactions.Data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.text.TextUtils
import android.util.Log

import java.util.UUID

import com.example.wallettransactions.DataItems.Accounts.AccountItem
import com.example.wallettransactions.DataItems.Operations.OperationItem

class WalletDbHelper(context: Context) : SQLiteOpenHelper(context, DATABASE_NAME, null, DATABASE_VERSION) {

    private val mContext: Context = context


    override fun onCreate(db: SQLiteDatabase) {
        // Строка для создания таблицы
        Log.w("SQLite", "Creating tables")

        db.execSQL("CREATE TABLE " + WalletContract.IconEntry.TABLE_NAME + " (" + iconTableBody() + ");")
/*CREATE TABLE icons (_id INTEGER PRIMARY KEY AUTOINCREMENT, name INT NOT NULL, resource INT NOT NULL, icon_type INT NOT NULL );*/

        CreateCategory_v_3(db)
        CreateOperationEntry_v_3(db)
        CreateOperationLink(db)
        CreateCurrencyEntry(db)
        CreateAccountOperatingEntry(db)
        CreateAccountAssetEntry(db)
        CreateDebtTables(db)
        CreateRate(db)
        createOperationTemplateTables(db)
        createSyncReloadSeen(db)

        createPartialUniqueIndexes(db)
        createUuidIndexes(db)
        createOperationUuidUnique(db)
        createOperationAccountIndexes(db)
        CreateViews(db)
        createSyncTriggers(db)
        createDerivedRatesTriggers(db)

        WalletFillData.InsertFirstDictionary(db, mContext)
    }

    // ── Тела CREATE TABLE для account/currency/currency_pair/icon ───────────
    //
    // Вынесены в отдельные методы (v72, доп. запрос пользователя 2026-09-05:
    // частичный уникальный индекс вместо обычного column-level UNIQUE) — одно
    // и то же тело используют и свежий CREATE TABLE (onCreate/CreateXxx ниже),
    // и пересборка уже существующей таблицы на апгрейде (см.
    // rebuildTableWithoutInlineUnique) — риск разойтись при будущей правке
    // одной из двух копий этим устраняется. "Unique" сознательно убран из
    // объявления колонки — его заменяет createPartialUniqueIndexes() ниже.

    private fun iconTableBody(): String {
        return WalletContract.IconEntry._ID + " INTEGER PRIMARY KEY AUTOINCREMENT, \n" +
             WalletContract.IconEntry.COLUMN_NAME + " INT NOT NULL, \n" +
             WalletContract.IconEntry.COLUMN_IMAGE + " BLOB NOT NULL, \n" +
             WalletContract.IconEntry.COLUMN_ICON_TYPE + " INT NOT NULL, \n" +
             // v86 — см. markIconOriginV86.
             WalletContract.IconEntry.COLUMN_ORIGIN + " INTEGER NOT NULL DEFAULT 0, \n" +
             SYNC_COLUMNS_DDL
    }

    private fun accountTableBody(): String {
        return WalletContract.AccountEntry._ID + " INTEGER PRIMARY KEY AUTOINCREMENT, \n" +
             WalletContract.AccountEntry.COLUMN_NAME + " TEXT NOT NULL, \n" +
             WalletContract.AccountEntry.COLUMN_COMMENT + " TEXT NOT NULL, \n" +
             WalletContract.AccountEntry.COLUMN_ICON_ID + " INT NOT NULL,\n" +
             WalletContract.AccountEntry.COLUMN_IS_ARCHIVED + " INT DEFAULT 0,\n" +
             // v75 — явный признак системности вместо распознавания по имени, см.
             // javadoc AccountItem.SystemKind и шаг v75 в onUpgrade ниже.
             WalletContract.AccountEntry.COLUMN_SYSTEM_KIND + " INT NOT NULL DEFAULT 0,\n" +
             // v76 — явный признак «кошелёк или категория», см. javadoc
             // AccountItem.Kind и шаг v76 в onUpgrade ниже.
             WalletContract.AccountEntry.COLUMN_KIND + " INT NOT NULL DEFAULT 0,\n" +
             // v92 — вид категории (0 расход, 1 доход, 2 оба), см. javadoc
             // AccountItem.CategoryKind и шаг v92 в onUpgrade ниже.
             WalletContract.AccountEntry.COLUMN_CATEGORY_KIND + " INT NOT NULL DEFAULT 2,\n" +
             // v88 — см. addFromSeedV88.
             WalletContract.AccountEntry.COLUMN_FROM_SEED + " INTEGER NOT NULL DEFAULT 0,\n" +
             SYNC_COLUMNS_DDL + ",\n" +
             " CONSTRAINT fk_account_icon_id FOREIGN KEY (" +
             WalletContract.AccountEntry.COLUMN_ICON_ID +
             ") REFERENCES " + WalletContract.IconEntry.TABLE_NAME + " (" +
             WalletContract.IconEntry._ID + ")"
    }

    private fun currencyTableBody(): String {
        return WalletContract.CurrencyEntry._ID + " INTEGER PRIMARY KEY AUTOINCREMENT, \n" +
             WalletContract.CurrencyEntry.COLUMN_NAME + " TEXT NOT NULL, \n" +
             WalletContract.CurrencyEntry.COLUMN_ISO_NAME + " TEXT NOT NULL, \n" +
             WalletContract.CurrencyEntry.COLUMN_ICON_ID + " INTEGER NOT NULL, \n" +
             WalletContract.CurrencyEntry.COLUMN_SYMBOL + " TEXT NOT NULL, \n" +
             WalletContract.CurrencyEntry.COLUMN_PRECISION + " INTEGER NOT NULL DEFAULT 2, \n" +
             // v85 — см. addCurrencyFlagsV85.
             WalletContract.CurrencyEntry.COLUMN_SHOW_IN_EQUIVALENT + " INTEGER NOT NULL DEFAULT 1, \n" +
             WalletContract.CurrencyEntry.COLUMN_IS_SHARED + " INTEGER NOT NULL DEFAULT 0, \n" +
             // v88 — см. addFromSeedV88.
             WalletContract.CurrencyEntry.COLUMN_FROM_SEED + " INTEGER NOT NULL DEFAULT 0, \n" +
             SYNC_COLUMNS_DDL + ", \n" +
             " CONSTRAINT fk_currency_icon_id FOREIGN KEY (" +
             WalletContract.CurrencyEntry.COLUMN_ICON_ID +
             ") REFERENCES " + WalletContract.IconEntry.TABLE_NAME + " (" +
             WalletContract.IconEntry._ID + ")"
    }

    private fun currencyPairTableBody(): String {
        return WalletContract.CurrencyPairEntry._ID + " INTEGER PRIMARY KEY AUTOINCREMENT, \n" +
             WalletContract.CurrencyPairEntry.COLUMN_SYMBOL + " TEXT NOT NULL, \n" +
             WalletContract.CurrencyPairEntry.COLUMN_BASE_CURRECNCY_ID + " integer NOT NULL, \n" +
             WalletContract.CurrencyPairEntry.COLUMN_QUOTE_CURRECNCY_ID + " INTEGER NOT NULL, \n" +
             WalletContract.CurrencyPairEntry.COLUMN_PRECISION + " INTEGER NOT NULL DEFAULT 5, \n" +
             // v85 — см. addCurrencyFlagsV85.
             WalletContract.CurrencyPairEntry.COLUMN_IS_SHARED + " INTEGER NOT NULL DEFAULT 0, \n" +
             // v88 — см. addFromSeedV88.
             WalletContract.CurrencyPairEntry.COLUMN_FROM_SEED + " INTEGER NOT NULL DEFAULT 0, \n" +
             SYNC_COLUMNS_DDL + ", \n" +
             " CONSTRAINT fk_currency_pair_base_currency_id FOREIGN KEY (" +
             WalletContract.CurrencyPairEntry.COLUMN_BASE_CURRECNCY_ID +
             ") REFERENCES " + WalletContract.CurrencyEntry.TABLE_NAME + " (" +
             WalletContract.CurrencyEntry._ID + ")," +
             " CONSTRAINT fk_currency_pair_quote_currency_id FOREIGN KEY (" +
             WalletContract.CurrencyPairEntry.COLUMN_QUOTE_CURRECNCY_ID +
             ") REFERENCES " + WalletContract.CurrencyEntry.TABLE_NAME + " (" +
             WalletContract.CurrencyEntry._ID + ")"
    }

    /**
     * Частичные уникальные индексы взамен обычного column-level UNIQUE,
     * снятого с v72 (см. rebuildTableWithoutInlineUnique) — уникальность
     * только среди живых (deleted_at IS NULL) строк, тот же приём, что и на
     * сервере (uq_account_name и т.п., см. wallet-api/schema/table/account.sql).
     * IF NOT EXISTS — вызывается и из onCreate (для новых установок, где
     * column-level UNIQUE никогда не было), и из шага v72 (для апгрейженных,
     * после пересборки таблиц).
     */
    private fun createPartialUniqueIndexes(db: SQLiteDatabase) {
        createAccountNameIndex(db)
        if (tableExists(db, WalletContract.CounterpartyEntry.TABLE_NAME)) createCounterpartyNameIndex(db)
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS uq_currency_name ON " +
                WalletContract.CurrencyEntry.TABLE_NAME + " (" + WalletContract.CurrencyEntry.COLUMN_NAME +
                ") WHERE " + WalletContract.CurrencyEntry.COLUMN_DELETED_AT + " IS NULL")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS uq_currency_iso_code ON " +
                WalletContract.CurrencyEntry.TABLE_NAME + " (" + WalletContract.CurrencyEntry.COLUMN_ISO_NAME +
                ") WHERE " + WalletContract.CurrencyEntry.COLUMN_DELETED_AT + " IS NULL")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS uq_currency_pair_symbol ON " +
                WalletContract.CurrencyPairEntry.TABLE_NAME + " (" + WalletContract.CurrencyPairEntry.COLUMN_SYMBOL +
                ") WHERE " + WalletContract.CurrencyPairEntry.COLUMN_DELETED_AT + " IS NULL")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS uq_icon_name ON " +
                WalletContract.IconEntry.TABLE_NAME + " (" + WalletContract.IconEntry.COLUMN_NAME +
                ") WHERE " + WalletContract.IconEntry.COLUMN_DELETED_AT + " IS NULL")
    }

    /**
     * Индекс на uuid для каждой из 9 синхронизируемых таблиц — понадобится
     * движку синка (org/docs/TODO_mobile_sync.md, Фаза 3, п. 4, ещё не
     * реализован): применяя входящую pull-строку, он первым делом ищет "есть
     * ли уже локальная строка с этим uuid" — без индекса это полный скан
     * таблицы на каждую входящую строку. IF NOT EXISTS — как и
     * createPartialUniqueIndexes, вызывается и из onCreate, и из шага v72.
     */
    private fun createUuidIndexes(db: SQLiteDatabase) {
        createUuidIndex(db, WalletContract.AccountEntry.TABLE_NAME)
        createUuidIndex(db, WalletContract.AccountOperatingEntry.TABLE_NAME)
        // См. createSyncTriggers: шаги v72/v82 идут раньше v89, где таблица появляется.
        if (tableExists(db, WalletContract.AccountAssetEntry.TABLE_NAME)) {
            createUuidIndex(db, WalletContract.AccountAssetEntry.TABLE_NAME)
        }
        // counterparty / account_debt — шаг v91, та же оговорка.
        if (tableExists(db, WalletContract.CounterpartyEntry.TABLE_NAME)) {
            createUuidIndex(db, WalletContract.CounterpartyEntry.TABLE_NAME)
            createUuidIndex(db, WalletContract.AccountDebtEntry.TABLE_NAME)
        }
        createUuidIndex(db, WalletContract.CurrencyEntry.TABLE_NAME)
        createUuidIndex(db, WalletContract.CurrencyPairEntry.TABLE_NAME)
        createUuidIndex(db, WalletContract.CurrencyPairRateEntry.TABLE_NAME)
        createUuidIndex(db, WalletContract.CurrencyConversionEntry.TABLE_NAME)
        createUuidIndex(db, WalletContract.IconEntry.TABLE_NAME)
        createUuidIndex(db, WalletContract.OperationEntry.TABLE_NAME)
        createUuidIndex(db, WalletContract.OperationLinkEntry.TABLE_NAME)
    }

    private fun createUuidIndex(db: SQLiteDatabase, table: String) {
        db.execSQL("CREATE INDEX IF NOT EXISTS ix_" + table + "_uuid ON " + table + " (uuid)")
    }

    /**
     * v81: поиск операций по счёту с любой стороны — частота «категория с этим кошельком»
     * на экране выбора (WalletDbLoader.LoadAccountUsage); заодно ускоряет остатки по
     * кошелькам, которые группируют по тем же колонкам. Только локальные: сервер
     * индексов клиента не видит.
     */
    private fun createOperationAccountIndexes(db: SQLiteDatabase) {
        val table = WalletContract.OperationEntry.TABLE_NAME
        val from = WalletContract.OperationEntry.COLUMN_FROM
        val to = WalletContract.OperationEntry.COLUMN_TO
        db.execSQL("CREATE INDEX IF NOT EXISTS ix_operation_acc_fr ON " + table + " (" + from + ", " + to + ")")
        db.execSQL("CREATE INDEX IF NOT EXISTS ix_operation_acc_to ON " + table + " (" + to + ", " + from + ")")
    }

    /**
     * Пересобирает таблицу, чтобы снять её "врождённый" column-level UNIQUE —
     * SQLite не даёт убрать его через ALTER TABLE, autoindex-ограничение
     * недоступно для DROP INDEX. Стандартная процедура SQLite для того, чего
     * не умеет ALTER TABLE (официальная "12-шаговая" последовательность):
     * переименовать старую таблицу в сторону, создать новую под старым именем
     * (без inline UNIQUE — его заменяет createPartialUniqueIndexes() выше),
     * перенести данные явным списком колонок, поправить sqlite_sequence
     * (иначе AUTOINCREMENT после пересборки начал бы выдавать уже
     * использованные id), удалить старую.
     *
     * Внешние ключи этому не мешают: во время onUpgrade это соединение ещё не
     * успело включить `PRAGMA foreign_keys` — [getWritableDatabase()]
     * включает его только ПОСЛЕ onCreate/onUpgrade, когда управление уже
     * вернулось из `super.getWritableDatabase()` — поэтому проверки
     * внешних ключей здесь не активны и порядок между таблицами не важен
     * (используется дружелюбный к зависимостям порядок — icon, currency,
     * currency_pair, account — но не потому, что без него что-то сломается).
     * Дублирующихся имён среди переносимых строк тоже не бывает: старая
     * таблица держала обычный (не частичный) UNIQUE на всём своём протяжении
     * жизни, а deleted_at ещё не мог быть проставлен ни одной строке до этой
     * миграции (soft-delete — тоже новшество v72).
     *
     * Триггеры на старой таблице SQLite роняет вместе с DROP TABLE — их
     * пересоздаёт последующий createSyncTriggers(db) в конце шага v72,
     * здесь заботиться не нужно.
     *
     * @param table           имя таблицы
     * @param columns         ВСЕ колонки в порядке, соответствующем
     *                        newTableBodySql — используется и для явного
     *                        списка в INSERT...SELECT, и как есть для
     *                        sqlite_sequence
     * @param newTableBodySql тело CREATE TABLE (без "CREATE TABLE x (" и ")") —
     *                        то же, что вернул бы соответствующий xxxTableBody()
     */
    private fun rebuildTableWithoutInlineUnique(db: SQLiteDatabase, table: String, columns: Array<String>, newTableBodySql: String) {
        val oldTable = table + "_pre_v72"
        val columnList = TextUtils.join(", ", columns)

        db.execSQL("ALTER TABLE " + table + " RENAME TO " + oldTable)
        db.execSQL("CREATE TABLE " + table + " (" + newTableBodySql + ")")
        db.execSQL("INSERT INTO " + table + " (" + columnList + ") SELECT " + columnList +
                " FROM " + oldTable)

        // Все 4 пересобираемые таблицы — INTEGER PRIMARY KEY AUTOINCREMENT по _id.
        db.execSQL("INSERT INTO sqlite_sequence (name, seq) " +
                "SELECT '" + table + "', COALESCE((SELECT MAX(_id) FROM " + table + "), 0) " +
                "WHERE NOT EXISTS (SELECT 1 FROM sqlite_sequence WHERE name='" + table + "')")
        db.execSQL("UPDATE sqlite_sequence SET seq = COALESCE((SELECT MAX(_id) FROM " + table + "), 0) " +
                "WHERE name='" + table + "'")

        db.execSQL("DROP TABLE " + oldTable)
    }

    /**
     * Триггеры "не забыл ли код-путь проставить dirty=1" (org/docs/TODO_mobile_sync.md,
     * Фаза 3 — решено использовать триггеры, а не патчить каждое место записи:
     * единого узкого CRUD-слоя на самом деле нет, минимум 4 места пишут в обход
     * WalletDbCRUD напрямую — TransactionActivity/IconEditDialog/RateEditDialog/
     * MoreActivity). `WHEN NEW.dirty = OLD.dirty` — единственный надёжный
     * признак "этот UPDATE не упоминал колонку dirty вообще" (в SQLite: если SET
     * не трогает колонку, NEW.<col> остаётся равен OLD.<col>) — именно тогда триггер
     * форсит dirty=1. Явный `SET dirty=0` по строке, где и так был 0, триггер
     * от «забыли» НЕ отличает (NEW.dirty = OLD.dirty) — поэтому синк-движок пишет
     * входящие с сервера изменения в два шага через dirty=2 (см.
     * `SyncEngine.updateFromServer`), иначе каждая обновлённая строка уходила
     * бы обратно на сервер. `AND dirty <> 1` в теле
     * останавливает рекурсию — вложенный UPDATE тоже попадает под этот же AFTER
     * UPDATE, но второй раз строка уже dirty=1 и под условие не подходит.
     */
    private fun createSyncTriggers(db: SQLiteDatabase) {
        createDirtyTrigger(db, WalletContract.AccountEntry.TABLE_NAME, WalletContract.AccountEntry._ID)
        createDirtyTrigger(db, WalletContract.AccountOperatingEntry.TABLE_NAME, WalletContract.AccountOperatingEntry._ID)
        // account_asset появляется шагом v89 — старые шаги апгрейда (v72) зовут этот метод раньше.
        if (tableExists(db, WalletContract.AccountAssetEntry.TABLE_NAME)) {
            createDirtyTrigger(db, WalletContract.AccountAssetEntry.TABLE_NAME, WalletContract.AccountAssetEntry._ID)
        }
        if (tableExists(db, WalletContract.CounterpartyEntry.TABLE_NAME)) {
            createDirtyTrigger(db, WalletContract.CounterpartyEntry.TABLE_NAME, WalletContract.CounterpartyEntry._ID)
            createDirtyTrigger(db, WalletContract.AccountDebtEntry.TABLE_NAME, WalletContract.AccountDebtEntry._ID)
        }
        // Шаблоны — шаги v94/v96; колонки синка есть только в новом виде таблиц.
        if (tableExists(db, WalletContract.OperationTemplateEntry.TABLE_NAME) &&
                columnExists(db, WalletContract.OperationTemplateEntry.TABLE_NAME,
                        WalletContract.OperationTemplateEntry.COLUMN_DIRTY)) {
            createTemplateDirtyTriggers(db)
        }
        createDirtyTrigger(db, WalletContract.CurrencyEntry.TABLE_NAME, WalletContract.CurrencyEntry._ID)
        createDirtyTrigger(db, WalletContract.CurrencyPairEntry.TABLE_NAME, WalletContract.CurrencyPairEntry._ID)
        createDirtyTrigger(db, WalletContract.IconEntry.TABLE_NAME, WalletContract.IconEntry._ID)
        createDirtyTrigger(db, WalletContract.OperationEntry.TABLE_NAME, WalletContract.OperationEntry._ID)
        createDirtyTrigger(db, WalletContract.CurrencyPairRateEntry.TABLE_NAME,
                WalletContract.CurrencyPairRateEntry.COLUMN_CURRENCY_PAIR_RATE,
                WalletContract.CurrencyPairRateEntry.COLUMN_DATE)
        createDirtyTrigger(db, WalletContract.CurrencyConversionEntry.TABLE_NAME,
                WalletContract.CurrencyConversionEntry.COLUMN_FROM_CURRENCY_ID,
                WalletContract.CurrencyConversionEntry.COLUMN_TO_CURRENCY_ID,
                WalletContract.CurrencyConversionEntry.COLUMN_NUM)
        createDirtyTrigger(db, WalletContract.OperationLinkEntry.TABLE_NAME,
                WalletContract.OperationLinkEntry.COLUMN_MAIN_ID,
                WalletContract.OperationLinkEntry.COLUMN_LINK_ID)
    }

    private fun createDirtyTrigger(db: SQLiteDatabase, table: String, vararg keyColumns: String) {
        val where = StringBuilder()
        for (i in 0 until keyColumns.size) {
            if (i > 0) where.append(" AND ")
            where.append(keyColumns[i]).append(" = NEW.").append(keyColumns[i])
        }
        db.execSQL("CREATE TRIGGER IF NOT EXISTS trg_" + table + "_dirty\n" +
                "AFTER UPDATE ON " + table + "\n" +
                "WHEN NEW.dirty = OLD.dirty\n" +
                "BEGIN\n" +
                "  UPDATE " + table + " SET dirty = 1 WHERE " + where + " AND dirty <> 1;\n" +
                "END;")
    }

    /**
     * ALTER TABLE ADD COLUMN для уже существующей (v68-71) базы. В отличие от
     * CREATE TABLE (см. SYNC_COLUMNS_DDL) здесь НЕЛЬЗЯ использовать выражение
     * `lower(hex(randomblob(16)))` как DEFAULT для uuid — SQLite разрешает
     * в ADD COLUMN только константный DEFAULT (dirty=1/deleted_at=NULL — константы,
     * тем и отделались; uuid — нет). Поэтому uuid добавляется БЕЗ значения по
     * умолчанию и сразу заполняется построчно — см. backfillUuid ниже.
     */
    private fun addSyncColumns(db: SQLiteDatabase, table: String) {
        db.execSQL("ALTER TABLE " + table + " ADD COLUMN uuid TEXT")
        db.execSQL("ALTER TABLE " + table + " ADD COLUMN dirty INTEGER NOT NULL DEFAULT 1")
        db.execSQL("ALTER TABLE " + table + " ADD COLUMN deleted_at INTEGER")
        db.execSQL("ALTER TABLE " + table + " ADD COLUMN updated_by_device TEXT")
    }

    private fun backfillUuid(db: SQLiteDatabase, table: String, vararg keyColumns: String) {
        val keyList = TextUtils.join(", ", keyColumns)
        val cursor = db.rawQuery("SELECT " + keyList + " FROM " + table, null)
        try {
            val where = StringBuilder()
            for (i in 0 until keyColumns.size) {
                if (i > 0) where.append(" AND ")
                where.append(keyColumns[i]).append(" = ?")
            }
            while (cursor.moveToNext()) {
                val values = ContentValues()
                values.put("uuid", UUID.randomUUID().toString())
                val whereArgs = arrayOfNulls<String>(keyColumns.size)
                for (i in 0 until keyColumns.size) {
                    whereArgs[i] = cursor.getString(i)
                }
                db.update(table, values, where.toString(), whereArgs)
            }
        } finally {
            cursor.close()
        }
    }

    /**
     * Бэкфилл uuid для `account_operating` на апгрейде — НЕ случайный (в
     * отличие от [backfillUuid]), а всегда равный uuid соответствующего
     * `account` (тот же `_id`). Инвариант с сервера
     * (wallet-api/schema/table/account_operating.sql: "uuid здесь всегда равен
     * account.uuid" — общий первичный ключ на уровне синка, а не только
     * локального `_id`) — иначе push уже существующих на апгрейженной базе
     * кошельков падал бы FK-ошибкой `fk_account_operating_account` на
     * сервере (там uuid — тоже часть внешнего ключа на account, не просто
     * колонка для галочки).
     */
    private fun backfillAccountOperatingUuid(db: SQLiteDatabase) {
        db.execSQL("UPDATE " + WalletContract.AccountOperatingEntry.TABLE_NAME +
                " SET uuid = (SELECT uuid FROM " + WalletContract.AccountEntry.TABLE_NAME +
                " WHERE " + WalletContract.AccountEntry.TABLE_NAME + "." + WalletContract.AccountEntry._ID +
                " = " + WalletContract.AccountOperatingEntry.TABLE_NAME + "." + WalletContract.AccountOperatingEntry._ID + ")")
    }

    /**
     * v73 — устраняет легаси-дубли `currency_pair_rate`: несколько строк
     * на один и тот же (пара, календарная дата), появившиеся из-за старого кода
     * (и `InsertCurrencyPairRate`, и `RateEditDialog.saveRate` раньше
     * писали `date` с временем, "yyyy-MM-dd HH:mm" — см. комментарий у
     * [InsertCurrencyPairRate] через `WalletFillData`, там же откуда
     * взят приём substr-сравнения). Оба места это уже не делают, но существующие
     * дубли, накопленные ДО правки, никуда не делись — а на сервере они бьются об
     * `uq_currency_pair_rate_ledger`/`uq_currency_pair_rate_reference`
     * (23505) при первом же push, откатывая ВСЮ транзакцию батча (не только эту
     * таблицу, см. push_batch в sync_repo.cpp) — и раз обе конфликтующие строки
     * остаются `dirty=1` после отката, следующий цикл синка повторяет ровно
     * тот же конфликт бесконечно.
     *
     * Для каждой группы (совпадают `currency_pair_id` и первые 10 символов
     * `date`) оставляем ОДНУ строку — с МАКСИМАЛЬНЫМ `rowid`, то есть
     * реально ПОСЛЕДНЮЮ вставленную физически (SQLite растит `rowid` строго
     * с каждым `INSERT`). Не по значению самого `date`: время в
     * легаси-строке — не момент ввода, а что угодно, что нёс исходный
     * `java.util.Date` (импорт CSV, ручной ввод) — оно может оказаться
     * МЕНЬШЕ у физически более новой строки, так что сравнивать нужно порядок
     * вставки, а не содержимое даты. Остальные — HARD DELETE, не soft-delete: это
     * не отдельные пользовательские записи, а чистый артефакт бага, tombstone на
     * них хранить незачем (курс — не проводка, ни один экран/отчёт не показывает
     * историю ПРАВОК одной даты). Дата выжившей строки нормализуется до
     * "yyyy-MM-dd", и она форсится `dirty=1` — она либо ещё не доезжала до
     * сервера (обе строки коллизировали в одном батче с самого начала), либо
     * доезжала под старым, содержащим время значением даты, которое теперь всё
     * равно поменялось.
     */
    private fun dedupeCurrencyPairRateDuplicates(db: SQLiteDatabase) {
        val table = WalletContract.CurrencyPairRateEntry.TABLE_NAME
        val pairCol = WalletContract.CurrencyPairRateEntry.COLUMN_CURRENCY_PAIR_RATE
        val dateCol = WalletContract.CurrencyPairRateEntry.COLUMN_DATE

        val groups = db.rawQuery(
                "SELECT " + pairCol + ", substr(" + dateCol + ", 1, 10) AS day, COUNT(*) AS c " +
                        "FROM " + table + " GROUP BY " + pairCol + ", day HAVING c > 1", null)
        try {
            while (groups.moveToNext()) {
                val pairId: Long = groups.getLong(0)
                val day = groups.getString(1)

                // rowid, не "date" — см. javadoc метода, почему именно так.
                var survivorRowId: Long
                var survivorDate: String? = null
                val rows = db.rawQuery(
                        "SELECT rowid, " + dateCol + " FROM " + table + " WHERE " + pairCol + " = ? " +
                                "AND substr(" + dateCol + ", 1, 10) = ? ORDER BY rowid DESC",
                        arrayOf<String>(pairId.toString(), day))
                try {
                    rows.moveToFirst()
                    survivorRowId = rows.getLong(0)
                    survivorDate = rows.getString(1)
                } finally {
                    rows.close()
                }

                val deleted = db.delete(table,
                        pairCol + " = ? AND substr(" + dateCol + ", 1, 10) = ? AND rowid <> ?",
                        arrayOf<String>(pairId.toString(), day, survivorRowId.toString()))
                Log.i(LOG_TAG, "dedupeCurrencyPairRateDuplicates: пара _id=" + pairId + ", дата " + day +
                        " — удалено дублей: " + deleted + ", оставлена rowid=" + survivorRowId + // not UI: лог
                        " (была date=" + survivorDate + ")") // not UI: лог

                val cv = ContentValues()
                cv.put(dateCol, day) // нормализуем до чистой даты, без времени
                cv.put("dirty", 1)
                db.update(table, cv, "rowid = ?", arrayOf<String>(survivorRowId.toString()))
            }
        } finally {
            groups.close()
        }
    }

    /**
     * v74 — чинит `account_operating.uuid`, который какое-то время (до
     * коммита "openapi", 2026-09-05) получал СВОЙ независимый случайный uuid
     * вместо uuid счёта того же `_id`: пути импорта
     * (`WalletImportData.ParseAndInsertAccount`), сидирования
     * (`WalletFillData.InsertSeedAccounts`, тогда ещё `InsertAccountsFromCsv`) и
     * `WalletDbCRUD.InsertOperatingAccount` нарушали инвариант
     * "`account_operating.uuid` = `account.uuid` того же счёта"
     * (см. javadoc [backfillAccountOperatingUuid], откуда взят сам
     * инвариант, и `wallet-api/schema/table/account_operating.sql` — там это
     * общий первичный ключ синка, часть внешнего ключа на `account`, а
     * не просто колонка для галочки).
     *
     * Строка со сторонним uuid уходила в push как есть — `dirty=1`
     * проставлялся исправно (через `DEFAULT`/триггер), баг был не в
     * outbox, а в самом значении uuid, — но сервер не находил `account`
     * с таким uuid ВООБЩЕ (это значение никогда и не было чьим-либо
     * `account.uuid`): `23503 fk_account_operating_account`,
     * откатывающий ВЕСЬ батч (реальный инцидент, `POST /sync/push`,
     * 2026-09-05). Раз откат не сбрасывает `dirty` ни у одной строки
     * батча (см. `SyncEngine.pushDirty`), то же самое сломанное значение
     * уходило бы в КАЖДЫЙ следующий цикл синка — вечный затор для всего
     * устройства, не только для этой одной строки.
     *
     * Тем же приёмом, что [backfillAccountOperatingUuid] на v72, но
     * точечно (только там, где uuid реально разошёлся с `account`) —
     * уже корректные строки трогать незачем, лишний повторный push им не
     * нужен.
     */
    private fun repairAccountOperatingUuidMismatch(db: SQLiteDatabase) {
        val cursor = db.rawQuery(
                "SELECT ao." + WalletContract.AccountOperatingEntry._ID + ", a.uuid " +
                        "FROM " + WalletContract.AccountOperatingEntry.TABLE_NAME + " ao " +
                        "JOIN " + WalletContract.AccountEntry.TABLE_NAME + " a " +
                        "  ON a." + WalletContract.AccountEntry._ID + " = ao." + WalletContract.AccountOperatingEntry._ID +
                        " WHERE ao.uuid <> a.uuid", null)
        var fixed = 0
        try {
            while (cursor.moveToNext()) {
                val id: Long = cursor.getLong(0)
                val correctUuid = cursor.getString(1)

                val values = ContentValues()
                values.put("uuid", correctUuid)
                values.put("dirty", 1)
                db.update(WalletContract.AccountOperatingEntry.TABLE_NAME, values,
                        WalletContract.AccountOperatingEntry._ID + " = ?",
                        arrayOf<String>(id.toString()))
                fixed++
            }
        } finally {
            cursor.close()
        }
        Log.i(LOG_TAG, "repairAccountOperatingUuidMismatch: исправлено строк account_operating: " + fixed)
    }

    private fun CreateRate(db: SQLiteDatabase) {

        db.execSQL("DROP table IF EXISTS "+ WalletContract.CurrencyPairEntry.TABLE_NAME)

        db.execSQL("CREATE TABLE " + WalletContract.CurrencyPairEntry.TABLE_NAME + " (" + currencyPairTableBody() + ");")

        db.execSQL("DROP table IF EXISTS "+ WalletContract.CurrencyPairRateEntry.TABLE_NAME)

        db.execSQL("CREATE TABLE " + WalletContract.CurrencyPairRateEntry.TABLE_NAME + " (" +
                currencyPairRateTableBody() + ");")
        createRateLiveIndex(db)

        createCurrencyConversionTable(db)
    }

    /**
     * Тело `currency_pair_rate` с v95 — без PRIMARY KEY: мягко удалённая строка не должна
     * занимать дату (openspec rates-clear-and-similar-filter). Один живой курс на дату держит
     * [createRateLiveIndex].
     */
    private fun currencyPairRateTableBody(): String =
        WalletContract.CurrencyPairRateEntry.COLUMN_CURRENCY_PAIR_RATE + " integer, \n" +
                WalletContract.CurrencyPairRateEntry.COLUMN_DATE + " DATETIME, \n" +
                WalletContract.CurrencyPairRateEntry.COLUMN_RATE + " DECIMAL(12,5), \n" +
                SYNC_COLUMNS_DDL + ", \n" +
                " CONSTRAINT fk_currency_pair_rate_currency_pair_id FOREIGN KEY (\n" +
                WalletContract.CurrencyPairRateEntry.COLUMN_CURRENCY_PAIR_RATE +
                ") REFERENCES " + WalletContract.CurrencyPairEntry.TABLE_NAME + " (\n" +
                WalletContract.CurrencyPairEntry._ID + ")"

    /** Один живой курс на (пару, дату) — как `uq_currency_pair_rate_ledger` на сервере. */
    private fun createRateLiveIndex(db: SQLiteDatabase) {
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS uq_currency_pair_rate_live ON " +
                WalletContract.CurrencyPairRateEntry.TABLE_NAME + " (" +
                WalletContract.CurrencyPairRateEntry.COLUMN_CURRENCY_PAIR_RATE + ", " +
                WalletContract.CurrencyPairRateEntry.COLUMN_DATE + ") WHERE " +
                WalletContract.CurrencyPairRateEntry.COLUMN_DELETED_AT + " IS NULL")
    }

    /**
     * v95 (openspec rates-clear-and-similar-filter): снимает PRIMARY KEY `(пара, дата)` с
     * `currency_pair_rate` — из-за него удалённый курс занимал дату, и новый курс на неё не
     * вставлялся, а входящая с сервера пара «удалённый + живой» на одну дату теряла вторую
     * строку. Пересборка по образцу [rebuildTableWithoutInlineUnique] (у таблицы нет `_id`,
     * поэтому отдельная функция): старая — в сторону, новая — под старым именем, перенос,
     * удаление старой, затем индекс, `uuid`-индекс, триггеры и вьюхи — они уходили вместе со
     * старой таблицей.
     */
    private fun rebuildRateTableWithoutPk(db: SQLiteDatabase) {
        val table = WalletContract.CurrencyPairRateEntry.TABLE_NAME
        val oldTable = table + "_pre_v95"
        val columns = arrayOf(WalletContract.CurrencyPairRateEntry.COLUMN_CURRENCY_PAIR_RATE,
                WalletContract.CurrencyPairRateEntry.COLUMN_DATE,
                WalletContract.CurrencyPairRateEntry.COLUMN_RATE,
                "uuid", "dirty", "deleted_at", "updated_by_device")
        val columnList = TextUtils.join(", ", columns)

        db.execSQL("ALTER TABLE " + table + " RENAME TO " + oldTable)
        db.execSQL("CREATE TABLE " + table + " (" + currencyPairRateTableBody() + ")")
        db.execSQL("INSERT INTO " + table + " (" + columnList + ") SELECT " + columnList + " FROM " + oldTable)
        db.execSQL("DROP TABLE " + oldTable)

        createRateLiveIndex(db)
        createUuidIndex(db, table)
        createDirtyTrigger(db, table,
                WalletContract.CurrencyPairRateEntry.COLUMN_CURRENCY_PAIR_RATE,
                WalletContract.CurrencyPairRateEntry.COLUMN_DATE)
        createDerivedRatesTriggers(db)
        CreateViews(db)
    }

    /**
     * Шаги маршрутов пересчёта (v93, openspec currency-conversion-routes): маршрут from → to — цепочка
     * строк с num 1…3, каждая называет пару и направление шага. Таблица пересоздаётся на апгрейде (SQLite
     * не умеет менять ограничения; данных в ней до v93 не было ни у кого).
     */
    private fun createCurrencyConversionTable(db: SQLiteDatabase) {
        db.execSQL("DROP table IF EXISTS "+ WalletContract.CurrencyConversionEntry.TABLE_NAME)

        db.execSQL("CREATE TABLE " + WalletContract.CurrencyConversionEntry.TABLE_NAME + " (\n" +
                WalletContract.CurrencyConversionEntry.COLUMN_FROM_CURRENCY_ID + " integer, \n" +
                WalletContract.CurrencyConversionEntry.COLUMN_TO_CURRENCY_ID + " integer, \n" +
                WalletContract.CurrencyConversionEntry.COLUMN_NUM  + " integer, \n" +
                WalletContract.CurrencyConversionEntry.COLUMN_CURRENCY_PAIR_ID + " integer, \n" +
                WalletContract.CurrencyConversionEntry.COLUMN_IS_REVERSE + " integer, \n" +
                SYNC_COLUMNS_DDL + ", \n" +
                " CONSTRAINT pk_currency_conversion PRIMARY KEY  (\n" +
                WalletContract.CurrencyConversionEntry.COLUMN_FROM_CURRENCY_ID +", " +
                WalletContract.CurrencyConversionEntry.COLUMN_TO_CURRENCY_ID +", " +
                WalletContract.CurrencyConversionEntry.COLUMN_NUM +
                "), \n" +
                " CONSTRAINT fk_currency_conversion_from_currency_id FOREIGN KEY (\n" +
                WalletContract.CurrencyConversionEntry.COLUMN_FROM_CURRENCY_ID +
                ") REFERENCES "+WalletContract.CurrencyEntry.TABLE_NAME+" (\n" +
                WalletContract.CurrencyPairEntry._ID+"),\n" +
                " CONSTRAINT fk_currency_conversion_to_currency_id FOREIGN KEY (\n" +
                WalletContract.CurrencyConversionEntry.COLUMN_TO_CURRENCY_ID +
                ") REFERENCES "+WalletContract.CurrencyEntry.TABLE_NAME+" (\n" +
                WalletContract.CurrencyPairEntry._ID+"),\n" +
                " CONSTRAINT fk_currency_conversion_currency_pair_id FOREIGN KEY (\n" +
                WalletContract.CurrencyConversionEntry.COLUMN_CURRENCY_PAIR_ID +
                ") REFERENCES "+WalletContract.CurrencyPairEntry.TABLE_NAME+" (\n" +
                WalletContract.CurrencyPairEntry._ID+"),\n" +
                // v93 (currency-conversion-routes): шаг маршрута — номер 1…3, концы различны.
                " CONSTRAINT ck_currency_conversion_num CHECK (num BETWEEN 1 AND 3),\n" +
                " CONSTRAINT ck_currency_conversion_sides CHECK (from_currency_id <> to_currency_id)\n" +
                ");")
    }

    /**
     * Кэш составных курсов (v93, openspec currency-conversion-routes, см. [DerivedRates]):
     * `currency_rate_derived` — строки (from, to, date, rate), `derived_rates_state` —
     * флаг «устарел». Не синкается; идемпотентно (CreateViews зовёт на любом пути апгрейда).
     */
    private fun createDerivedRatesTables(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS currency_rate_derived (\n" +
                "from_currency_id INTEGER NOT NULL, to_currency_id INTEGER NOT NULL,\n" +
                "date TEXT NOT NULL, rate REAL NOT NULL,\n" +
                "PRIMARY KEY (from_currency_id, to_currency_id, date)) WITHOUT ROWID")
        db.execSQL("CREATE TABLE IF NOT EXISTS derived_rates_state (_id INTEGER PRIMARY KEY, stale INTEGER NOT NULL)")
        db.execSQL("INSERT OR IGNORE INTO derived_rates_state (_id, stale) VALUES (1, 1)")
    }

    /**
     * Любое изменение исходных данных курса — курса пары, пары, валюты, шага маршрута — помечает
     * кэш устаревшим; [DerivedRates.ensureFresh] перестроит его перед чтением.
     */
    private fun createDerivedRatesTriggers(db: SQLiteDatabase) {
        val tables = arrayOf(
                WalletContract.CurrencyPairRateEntry.TABLE_NAME,
                WalletContract.CurrencyPairEntry.TABLE_NAME,
                WalletContract.CurrencyEntry.TABLE_NAME,
                WalletContract.CurrencyConversionEntry.TABLE_NAME)
        val events = arrayOf("INSERT", "UPDATE", "DELETE")
        for (table in tables) {
            if (!tableExists(db, table)) continue
            for (event in events) {
                db.execSQL("CREATE TRIGGER IF NOT EXISTS trg_" + table + "_derived_" + event.toLowerCase(java.util.Locale.ROOT) + "\n" +
                        "AFTER " + event + " ON " + table + "\n" +
                        "BEGIN\n" +
                        "  UPDATE derived_rates_state SET stale = 1 WHERE stale = 0;\n" +
                        "END;")
            }
        }
    }

    private fun CreateViews(db: SQLiteDatabase) {
        createDerivedRatesTables(db) // вьюха курса читает currency_rate_derived
        // v91: v_operation джойнит account_debt. Шаги апгрейда до v91 (v84, v89) тоже
        // пересоздают вьюхи — таблица к этому моменту должна существовать; триггеры и
        // индексы ей добавит сам шаг v91.
        CreateDebtTables(db)

        // v72 (org/docs/TODO_mobile_sync.md, Фаза 3, п.1): все представления ниже
        // получили фильтр deleted_at IS NULL — мягко удалённая строка не должна
        // быть видна как живая, но должна дожить до синка как обычное изменение
        // (см. SYNC_COLUMNS_DDL выше). Зеркально серверным вьюхам
        // (wallet-api/schema/view/*.sql) с одним отличием, тоже зеркальным: v_operation
        // НЕ фильтрует сами account/account_operating по deleted_at — операция на
        // мягко удалённый счёт обязана остаться видимой в истории (см. комментарий
        // в wallet-api/schema/view/v_operation.sql), фильтруется только сама операция.

        db.execSQL("DROP view IF EXISTS v_account_expanse")
        db.execSQL("CREATE VIEW v_account_expanse\n" +
                "as select a.*\n" +
                "from " + WalletContract.AccountEntry.TABLE_NAME + " a\n" +
                "left join " + WalletContract.AccountOperatingEntry.TABLE_NAME +" ao\n" +
                "on ao."+ WalletContract.AccountOperatingEntry._ID +" = a."+ WalletContract.AccountEntry._ID +"\n" +
                "and ao.deleted_at is null\n" +
                "where a.deleted_at is null\n" +
                "and ao._id is null")

        db.execSQL("DROP view IF EXISTS v_account_operating")

        db.execSQL("CREATE VIEW v_account_operating\n" +
                "as select a._id, a.name, a.comment, a.icon_id , ao.currency_id \n" +
                "from " + WalletContract.AccountEntry.TABLE_NAME + " a\n" +
                "left join " + WalletContract.AccountOperatingEntry.TABLE_NAME +" ao\n" +
                "on ao."+ WalletContract.AccountOperatingEntry._ID +" = a."+ WalletContract.AccountEntry._ID +"\n" +
                "and ao.deleted_at is null\n" +
                "where a.deleted_at is null")

        db.execSQL("DROP VIEW IF EXISTS v_currency_conversion")

        // v93 (currency-conversion-routes): currency_conversion теперь хранит ШАГИ маршрутов, а не
        // подмену пары у направления — вьюха её больше не подмешивает (как на сервере).
        db.execSQL("CREATE VIEW v_currency_conversion\n" +
                "as \n" +
                "select fc._id from_currency_id, fc.name from_currency_name, fc.iso_code from_currency_iso,\n" +
                "tc._id to_currency_id, tc.name to_currency_name, tc.iso_code to_currency_iso,\n" +
                "fk.currency_pair_id currency_pair_id, \n" +
                "fk.num num, \n" +
                "fk.is_reverse is_reverse\n" +
                "from (\n" +
                "select \"_id\" currency_pair_id, base_currency_id from_currency_id, quote_currency_id to_currency_id, 1 num, 0 is_reverse\n" +
                "from currency_pair cp \n" +
                "where cp.deleted_at is null\n" +
                "union \n" +
                "select \"_id\" currency_pair_id, quote_currency_id from_currency_id, base_currency_id to_currency_id, 1 num, 1 is_reverse\n" +
                "from currency_pair cp\n" +
                "where cp.deleted_at is null ) fk\n" +
                "join currency fc\n" +
                "on fc.\"_id\" = fk.from_currency_id and fc.deleted_at is null\n" +
                "join currency tc\n" +
                "on tc.\"_id\" = fk.to_currency_id and tc.deleted_at is null;")

        db.execSQL("drop VIEW IF EXISTS v_currency_conversion_rate;\n")

        // Один курс на (from, to, date). Если заведены обе пары — прямая (ALLEUR) и
        // обратная (EURALL) — а выбора в currency_conversion нет, v_currency_conversion
        // даёт направление ALL→EUR дважды, и все запросы, что джойнят курс по
        // max(date), удваивали строку: кошелёк в остатке (WalletDbLoader.LoadBalancesPerWallet),
        // операцию в v_operation_eq. Обратная пара уступает прямой: прямой курс введён
        // как есть, обратный — 1/x от другого числа.
        db.execSQL("CREATE VIEW v_currency_conversion_rate\n" +
                "as\n" +
                "select \n" +
                "from_currency_id, from_currency_name, from_currency_iso,\n" +
                "to_currency_id, to_currency_name, to_currency_iso,\n" +
                "date,\n" +
                "case when is_reverse = 1 then 1.0/rate else rate end rate \n" +
                "from v_currency_conversion cc\n" +
                "join currency_pair_rate r\n" +
                "on r.currency_pair_id = cc.currency_pair_id and r.deleted_at is null\n" +
                "join currency_pair p\n" +
                "on p._id = cc.currency_pair_id and p.deleted_at is null\n" +
                "where not (cc.is_reverse = 1 and exists (\n" +
                "  select 1 from v_currency_conversion d\n" +
                "  join currency_pair_rate dr\n" +
                "  on dr.currency_pair_id = d.currency_pair_id and dr.deleted_at is null\n" +
                "  where d.is_reverse = 0 and d.from_currency_id = cc.from_currency_id\n" +
                "  and d.to_currency_id = cc.to_currency_id and dr.date = r.date))\n" +
                "union select _id, name, iso_code , _id, name, iso_code , '2000-01-01', 1 from currency c where c.deleted_at is null\n" +
                // v93: составные курсы (маршрут, кросс через USD) — кэш DerivedRates, см. его javadoc.
                "union select d.from_currency_id, fc.name, fc.iso_code, d.to_currency_id, tc.name, tc.iso_code, d.date, d.rate\n" +
                "from currency_rate_derived d\n" +
                "join currency fc on fc._id = d.from_currency_id and fc.deleted_at is null\n" +
                "join currency tc on tc._id = d.to_currency_id and tc.deleted_at is null;")

        db.execSQL("drop VIEW IF EXISTS v_operation;\n")

        db.execSQL("create view v_operation\n" +
                "as \n" +
                "select o._id, o.date, o.acc_fr_id, o.acc_to_id, o.amount, o.comment , acf.name acc_fr_name, act.name acc_to_name, COALESCE(aof.currency_id , aot.currency_id ) currency_id\n" +
                ", case when aof._id is not null then 1 else 0 end acc_from_is_operating\n" +
                ", case when aot._id is not null then 1 else 0 end acc_to_is_operating\n" +
                // v89 (capital-assets, design п. 5): переоценка — одна из сторон счёт с
                // system_kind = 3. Тот же признак, что у wallet-api (без фильтра deleted_at
                // по счёту); доход, расход и плитки-фильтры исключают is_revaluation = 1.
                ", case when acf.system_kind = 3 or act.system_kind = 3 then 1 else 0 end is_revaluation\n" +
                // v91 (debts, design D5): сторона — долговой кошелёк (живая строка account_debt).
                // Нужна пикеру, подписи в ленте и «В долг / из долга»; доход и расход не меняет —
                // переводы между кошельками в них и так не входят.
                ", case when adf._id is not null then 1 else 0 end acc_from_is_debt\n" +
                ", case when adt._id is not null then 1 else 0 end acc_to_is_debt\n" +
                "from operation o \n" +
                "join account acf\n" +
                "on acf._id = o.acc_fr_id \n" +
                "join account act \n" +
                "on act._id = o.acc_to_id \n" +
                "left join account_operating aof\n" +
                "on aof._id  = acf._id and aof.deleted_at is null\n" +
                "left join account_operating aot \n" +
                "on  aot._id  =  act._id and aot.deleted_at is null\n" +
                "left join account_debt adf\n" +
                "on adf._id = acf._id and adf.deleted_at is null\n" +
                "left join account_debt adt\n" +
                "on adt._id = act._id and adt.deleted_at is null\n" +
                "where o.deleted_at is null;")

        db.execSQL("drop VIEW IF EXISTS v_operation_eq;\n")

        db.execSQL("CREATE VIEW v_operation_eq\n" +
                "as\n" +
                "select o._id, o.date, o.acc_fr_id, o.acc_to_id, o.amount, o.comment , o.acc_fr_name, o.acc_from_is_operating, o.acc_to_name, o.acc_to_is_operating,o.currency_id, o.to_currency_id, \n" +
                "o.max_date_rate, r.rate , round(r.rate*o.amount,2) amount_eq, o.is_revaluation, o.acc_from_is_debt, o.acc_to_is_debt \n" +
                "from\n" +
                "(\n" +
                "select o._id, o.date, o.acc_fr_id, o.acc_to_id, o.amount, o.comment , o.acc_fr_name, o.acc_from_is_operating,\n" +
                "o.acc_to_name, o.acc_to_is_operating, o.currency_id, cc._id to_currency_id, max(rld.date) max_date_rate , cc._id, o.is_revaluation, o.acc_from_is_debt, o.acc_to_is_debt \n" +
                "  from v_operation o\n" +
                "  cross join currency cc \n" +
                "  left join v_currency_conversion_rate rld\n" +
                "    on rld.from_currency_id = o.currency_id and rld.to_currency_id =cc._id and o.date >= rld.date\n" +
                " where cc.deleted_at is null\n" +
                " group by o._id, o.date, o.acc_fr_id, o.acc_to_id, o.amount, o.comment , o.acc_fr_name, o.acc_from_is_operating, o.acc_to_name, o.acc_to_is_operating, \n" +
                " o.currency_id,  cc._id, o.is_revaluation, o.acc_from_is_debt, o.acc_to_is_debt \n" +
                " ) o \n" +
                "left join v_currency_conversion_rate r\n" +
                "  on r.to_currency_id =o.to_currency_id and r.from_currency_id = o.currency_id and o.max_date_rate = r.date;\n")
    }




    override fun getWritableDatabase(): SQLiteDatabase {
        val db = super.getWritableDatabase()
        db.execSQL("PRAGMA foreign_keys = ON;")
        // Кэш составных курсов (v93): перестраивается, если триггеры пометили его устаревшим.
        DerivedRates.ensureFresh(db)
        return db
    }

    private fun CreateCurrencyEntry(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE " + WalletContract.CurrencyEntry.TABLE_NAME + " (" + currencyTableBody() + ");")
/*CREATE TABLE currency (_id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, iso_code TEXT NOT NULL, icon_id INTEGER NOT NULL,
CONSTRAINT fk_currency_icon_id FOREIGN KEY (icon_id) REFERENCES icons (_id));
*/
    }

    private fun CreateAccountOperatingEntry(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE " + WalletContract.AccountOperatingEntry.TABLE_NAME + "\n (" +
                WalletContract.AccountOperatingEntry._ID + " INTEGER PRIMARY KEY, \n" +
                WalletContract.AccountOperatingEntry.COLUMN_CURRENCY_ID + " INTEGER NOT NULL, \n" +
                SYNC_COLUMNS_DDL + ",\n" +
                "CONSTRAINT fk_account_operating_currencies_id FOREIGN KEY (" +
                 WalletContract.AccountOperatingEntry.COLUMN_CURRENCY_ID +
                ") REFERENCES "+WalletContract.CurrencyEntry.TABLE_NAME+" (" +
                WalletContract.CurrencyEntry._ID +
                ")\n, CONSTRAINT fk_account_operating_id FOREIGN KEY (" +
                WalletContract.AccountOperatingEntry._ID +
                ") REFERENCES "+WalletContract.AccountEntry.TABLE_NAME+" (" +
                WalletContract.AccountEntry._ID +
                "));")
/*CREATE TABLE account_operating (_id INTEGER PRIMARY KEY, currency_id TEXT NOT NULL,
CONSTRAINT fk_currencies_id FOREIGN KEY (currency_id) REFERENCES currencies (_id));*/
    }

    /**
     * Шаг v89 (openspec capital-assets, design п. 2): таблица `account_asset` с
     * триггером dirty и индексом uuid, вьюхи с колонкой `is_revaluation` и флаг
     * однократного перечита потока ledger — прежняя версия пропускала строки
     * `account_asset` в pull, а курсор уходил дальше
     * (`SyncEngine.pullAll`, `AppSettings.isLedgerRereadPending`).
     */
    fun upgradeToCapitalAssetsV89(db: SQLiteDatabase) {
        CreateAccountAssetEntry(db)
        createDirtyTrigger(db, WalletContract.AccountAssetEntry.TABLE_NAME, WalletContract.AccountAssetEntry._ID)
        createUuidIndex(db, WalletContract.AccountAssetEntry.TABLE_NAME)
        CreateViews(db)
        if (mContext != null) com.example.wallettransactions.AppSettings.setLedgerRereadPending(mContext, true)
    }

    /**
     * Шаг v91 (openspec debts, design D2): таблицы долгов с триггерами dirty и индексами uuid,
     * вьюхи с `acc_from_is_debt`/`acc_to_is_debt` и флаг однократного перечита
     * ledger — прежняя версия пропускала строки `counterparty`/`account_debt` в
     * pull, а курсор уходил дальше. Тот же флаг, что у v89: если оба шага идут подряд,
     * перечит один.
     */
    fun upgradeToDebtsV91(db: SQLiteDatabase) {
        CreateDebtTables(db)
        createDirtyTrigger(db, WalletContract.CounterpartyEntry.TABLE_NAME, WalletContract.CounterpartyEntry._ID)
        createDirtyTrigger(db, WalletContract.AccountDebtEntry.TABLE_NAME, WalletContract.AccountDebtEntry._ID)
        createUuidIndex(db, WalletContract.CounterpartyEntry.TABLE_NAME)
        createUuidIndex(db, WalletContract.AccountDebtEntry.TABLE_NAME)
        CreateViews(db)
        if (mContext != null) {
            com.example.wallettransactions.AppSettings.setLedgerRereadPending(mContext, true)
            com.example.wallettransactions.AppSettings.setDebtsRedirtyPending(mContext, true)
        }
    }

    private fun InsertAccountOperatingEntry(db: SQLiteDatabase, accId: Long, curId: Long) {
        val values = ContentValues()
        values.put(WalletContract.AccountOperatingEntry.COLUMN_CURRENCY_ID, curId)
        values.put(WalletContract.AccountOperatingEntry._ID, accId)
        // uuid = account.uuid того же счёта — см. javadoc backfillAccountOperatingUuid ниже,
        // тот же инвариант (wallet-api/schema/table/account_operating.sql).
        val c = db.rawQuery("SELECT uuid FROM " + WalletContract.AccountEntry.TABLE_NAME +
                " WHERE " + WalletContract.AccountEntry._ID + "=?", arrayOf<String>(accId.toString()))
        try {
            if (c.moveToFirst()) values.put(WalletContract.AccountOperatingEntry.COLUMN_UUID, c.getString(0))
        } finally {
            c.close()
        }

        val newRowId: Long = db.insert(WalletContract.AccountOperatingEntry.TABLE_NAME, null, values)
    }


    private fun CreateOperationEntry_v_3(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE " + WalletContract.OperationEntry.TABLE_NAME + " (\n" +
                WalletContract.OperationEntry._ID + " INTEGER PRIMARY KEY AUTOINCREMENT, \n" +
                WalletContract.OperationEntry.COLUMN_DATE + " DATETIME NOT NULL, \n" +
                WalletContract.OperationEntry.COLUMN_FROM + " INTEGER NOT NULL REFERENCES "+WalletContract.AccountEntry.TABLE_NAME+" ("+WalletContract.AccountEntry._ID+"), \n" +
                WalletContract.OperationEntry.COLUMN_TO + " INTEGER NOT NULL REFERENCES "+WalletContract.AccountEntry.TABLE_NAME+" ("+WalletContract.AccountEntry._ID+"), \n" +
                WalletContract.OperationEntry.COLUMN_AMOUNT + " DECIMAL(15,2) NOT NULL, \n" +
                WalletContract.OperationEntry.COLUMN_COMMENT + " TEXT NOT NULL, \n" +
                SYNC_COLUMNS_DDL + ");")

/*CREATE TABLE transaction (
_id INTEGER PRIMARY KEY AUTOINCREMENT,
date DATETIME NOT NULL,
acc_fr_id INTEGER NOT NULL REFERENCES accounts (_id),
acc_to_id INTEGER NOT NULL REFERENCES accounts (_id),
amount_rc DECIMAL(15,2) NULL,
amount_fc DECIMAL(15,2),
amount_tc DECIMAL(15,2), comment TEXT NOT NULL);
-- operation definition*/
    }



    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 68) {
            // Full recreate for very old versions — falls through to drop+create below
        } else {
            // Incremental migrations for 68+
            if (oldVersion < 69) {
                db.execSQL("ALTER TABLE " + WalletContract.CurrencyEntry.TABLE_NAME +
                        " ADD COLUMN " + WalletContract.CurrencyEntry.COLUMN_PRECISION +
                        " INTEGER NOT NULL DEFAULT 2")
            }
            if (oldVersion < 70) {
                db.execSQL("ALTER TABLE " + WalletContract.CurrencyPairEntry.TABLE_NAME +
                        " ADD COLUMN " + WalletContract.CurrencyPairEntry.COLUMN_PRECISION +
                        " INTEGER NOT NULL DEFAULT 5")
            }
            if (oldVersion < 71) {
                // Только добавляем таблицу связей — операции трогать нельзя, их тут тысячи.
                CreateOperationLink(db)
            }
            if (oldVersion < 72) {
                // org/docs/TODO_mobile_sync.md, Фаза 3, п.1 — см. javadoc
                // addSyncColumns/backfillUuid/createSyncTriggers выше, почему это
                // несколько шагов на таблицу, а не единый ALTER.
                addSyncColumns(db, WalletContract.AccountEntry.TABLE_NAME)
                addSyncColumns(db, WalletContract.AccountOperatingEntry.TABLE_NAME)
                addSyncColumns(db, WalletContract.CurrencyEntry.TABLE_NAME)
                addSyncColumns(db, WalletContract.CurrencyPairEntry.TABLE_NAME)
                addSyncColumns(db, WalletContract.CurrencyPairRateEntry.TABLE_NAME)
                addSyncColumns(db, WalletContract.CurrencyConversionEntry.TABLE_NAME)
                addSyncColumns(db, WalletContract.IconEntry.TABLE_NAME)
                addSyncColumns(db, WalletContract.OperationEntry.TABLE_NAME)
                if (oldVersion >= 71) {
                    // oldVersion < 71 уже создал operation_link ЗАНОВО чуть выше
                    // через CreateOperationLink() — она сразу включает
                    // SYNC_COLUMNS_DDL, повторный ALTER здесь упал бы на
                    // "duplicate column name".
                    addSyncColumns(db, WalletContract.OperationLinkEntry.TABLE_NAME)
                }

                backfillUuid(db, WalletContract.AccountEntry.TABLE_NAME, WalletContract.AccountEntry._ID)
                // НЕ generic backfillUuid — account_operating.uuid обязан совпасть с
                // account.uuid того же счёта (см. javadoc ниже), а не быть своим
                // случайным значением.
                backfillAccountOperatingUuid(db)
                backfillUuid(db, WalletContract.CurrencyEntry.TABLE_NAME, WalletContract.CurrencyEntry._ID)
                backfillUuid(db, WalletContract.CurrencyPairEntry.TABLE_NAME, WalletContract.CurrencyPairEntry._ID)
                backfillUuid(db, WalletContract.CurrencyPairRateEntry.TABLE_NAME,
                        WalletContract.CurrencyPairRateEntry.COLUMN_CURRENCY_PAIR_RATE,
                        WalletContract.CurrencyPairRateEntry.COLUMN_DATE)
                backfillUuid(db, WalletContract.CurrencyConversionEntry.TABLE_NAME,
                        WalletContract.CurrencyConversionEntry.COLUMN_FROM_CURRENCY_ID,
                        WalletContract.CurrencyConversionEntry.COLUMN_TO_CURRENCY_ID,
                        WalletContract.CurrencyConversionEntry.COLUMN_NUM)
                backfillUuid(db, WalletContract.IconEntry.TABLE_NAME, WalletContract.IconEntry._ID)
                backfillUuid(db, WalletContract.OperationEntry.TABLE_NAME, WalletContract.OperationEntry._ID)
                // Безопасно всегда: для oldVersion<71 таблица только что создана
                // пустой (backfill — no-op), для oldVersion>=71 реально заполняет
                // уже существующие строки.
                backfillUuid(db, WalletContract.OperationLinkEntry.TABLE_NAME,
                        WalletContract.OperationLinkEntry.COLUMN_MAIN_ID,
                        WalletContract.OperationLinkEntry.COLUMN_LINK_ID)

                // Снимаем обычный (не частичный) column-level UNIQUE с
                // account.name/currency.name/currency.iso_code/currency_pair.symbol/
                // icon.name — иначе tombstone (см. soft-delete выше) навсегда занимал
                // бы своё имя. ALTER TABLE такое не умеет — только пересборка
                // (см. javadoc rebuildTableWithoutInlineUnique). Порядок —
                // icon → currency → currency_pair → account, по зависимостям FK
                // (не обязателен по факту, см. тот же javadoc, но нагляднее).
                rebuildTableWithoutInlineUnique(db, WalletContract.IconEntry.TABLE_NAME,
                        arrayOf<String>(WalletContract.IconEntry._ID, WalletContract.IconEntry.COLUMN_NAME,
                                WalletContract.IconEntry.COLUMN_IMAGE, WalletContract.IconEntry.COLUMN_ICON_TYPE,
                                "uuid", "dirty", "deleted_at", "updated_by_device"),
                        iconTableBody())
                rebuildTableWithoutInlineUnique(db, WalletContract.CurrencyEntry.TABLE_NAME,
                        arrayOf<String>(WalletContract.CurrencyEntry._ID, WalletContract.CurrencyEntry.COLUMN_NAME,
                                WalletContract.CurrencyEntry.COLUMN_ISO_NAME, WalletContract.CurrencyEntry.COLUMN_ICON_ID,
                                WalletContract.CurrencyEntry.COLUMN_SYMBOL, WalletContract.CurrencyEntry.COLUMN_PRECISION,
                                "uuid", "dirty", "deleted_at", "updated_by_device"),
                        currencyTableBody())
                rebuildTableWithoutInlineUnique(db, WalletContract.CurrencyPairEntry.TABLE_NAME,
                        arrayOf<String>(WalletContract.CurrencyPairEntry._ID, WalletContract.CurrencyPairEntry.COLUMN_SYMBOL,
                                WalletContract.CurrencyPairEntry.COLUMN_BASE_CURRECNCY_ID,
                                WalletContract.CurrencyPairEntry.COLUMN_QUOTE_CURRECNCY_ID,
                                WalletContract.CurrencyPairEntry.COLUMN_PRECISION,
                                "uuid", "dirty", "deleted_at", "updated_by_device"),
                        currencyPairTableBody())
                rebuildTableWithoutInlineUnique(db, WalletContract.AccountEntry.TABLE_NAME,
                        arrayOf<String>(WalletContract.AccountEntry._ID, WalletContract.AccountEntry.COLUMN_NAME,
                                WalletContract.AccountEntry.COLUMN_COMMENT, WalletContract.AccountEntry.COLUMN_ICON_ID,
                                WalletContract.AccountEntry.COLUMN_IS_ARCHIVED,
                                "uuid", "dirty", "deleted_at", "updated_by_device"),
                        accountTableBody())
                createPartialUniqueIndexes(db)
                createUuidIndexes(db)

                // Представления не патчатся инкрементально сами по себе (CreateViews
                // раньше вызывалась только из onCreate/full-recreate) — пересоздаём
                // явно; CreateViews сама начинает каждый блок с DROP VIEW IF EXISTS,
                // так что безопасно звать её здесь поверх уже существующих вьюх.
                CreateViews(db)
                createSyncTriggers(db)
            }
            if (oldVersion < 73) {
                // org/docs/TODO_mobile_sync.md — легаси-дубли currency_pair_rate,
                // см. dedupeCurrencyPairRateDuplicates(): на v72 backfillUuid ещё
                // не различал их от настоящих отдельных строк (natural key был
                // full timestamp, не календарная дата), так что каждая такая
                // строка уже получила СВОЙ uuid и без этого шага так и продолжит
                // валить push на uq_currency_pair_rate_ledger/_reference (23505),
                // откатывая ВЕСЬ батч целиком — не только эту таблицу.
                dedupeCurrencyPairRateDuplicates(db)
            }
            if (oldVersion < 74) {
                // Реальная находка (2026-09-05, POST /sync/push, 23503
                // fk_account_operating_account) — см. javadoc
                // repairAccountOperatingUuidMismatch().
                repairAccountOperatingUuidMismatch(db)
            }
            if (oldVersion < 75) {
                // v75: явный признак системности вместо распознавания по имени
                // (AccountItem.isSystemName) — см. javadoc AccountItem.SystemKind.
                // Бэкфилл здесь — ЕДИНСТВЕННОЕ оставшееся легитимное место сравнения
                // по имени: ровно момент превращения старого неявного состояния в
                // новое явное, дальше по коду имя больше нигде не участвует в
                // определении системности.
                if (!columnExists(db, WalletContract.AccountEntry.TABLE_NAME,
                        WalletContract.AccountEntry.COLUMN_SYSTEM_KIND)) {
                    // Апгрейд из oldVersion>=72: колонки ещё нет — добавляем. Апгрейд
                    // из ОЧЕНЬ старой базы (oldVersion<72) её уже завёл шаг v72 чуть
                    // выше через rebuildTableWithoutInlineUnique(accountTableBody()) —
                    // тот код уже видит текущий accountTableBody() с system_kind, так
                    // что здесь ALTER TABLE упал бы на "duplicate column name".
                    db.execSQL("ALTER TABLE " + WalletContract.AccountEntry.TABLE_NAME +
                            " ADD COLUMN " + WalletContract.AccountEntry.COLUMN_SYSTEM_KIND +
                            " INTEGER NOT NULL DEFAULT 0")
                }
                db.execSQL("UPDATE " + WalletContract.AccountEntry.TABLE_NAME +
                        " SET " + WalletContract.AccountEntry.COLUMN_SYSTEM_KIND + " = " +
                        AccountItem.SystemKind.TRANSFER.value +
                        " WHERE " + WalletContract.AccountEntry.COLUMN_NAME +
                        " = '" + AccountItem.SYSTEM_TRANSFER_NAME + "' COLLATE NOCASE")
                db.execSQL("UPDATE " + WalletContract.AccountEntry.TABLE_NAME +
                        " SET " + WalletContract.AccountEntry.COLUMN_SYSTEM_KIND + " = " +
                        AccountItem.SystemKind.TRANSFER_COMMISSION.value +
                        " WHERE " + WalletContract.AccountEntry.COLUMN_NAME +
                        " = '" + AccountItem.SYSTEM_COMMISSION_NAME + "' COLLATE NOCASE")
            }
            if (oldVersion < 76) {
                // v76: явный признак «кошелёк или категория» вместо вычисления через
                // JOIN на account_operating — см. javadoc AccountItem.Kind и
                // wallet-api/schema/table/account.sql (обсуждение 2026-09-09). Бэкфилл
                // здесь — по наличию ЖИВОЙ строки в account_operating: ровно то же
                // правило, что уже применяет WalletDbLoader.LoadAccounts (curId != 0)
                // и v_account_operating, так что результат для уже существующих
                // счетов не меняется, просто перестаёт вычисляться на лету.
                if (!columnExists(db, WalletContract.AccountEntry.TABLE_NAME,
                        WalletContract.AccountEntry.COLUMN_KIND)) {
                    // Апгрейд из oldVersion>=72: колонки ещё нет — добавляем. Апгрейд
                    // из ОЧЕНЬ старой базы (oldVersion<72) её уже завёл шаг v72 чуть
                    // выше через rebuildTableWithoutInlineUnique(accountTableBody()) —
                    // тот код уже видит текущий accountTableBody() с kind, так что
                    // здесь ALTER TABLE упал бы на "duplicate column name".
                    db.execSQL("ALTER TABLE " + WalletContract.AccountEntry.TABLE_NAME +
                            " ADD COLUMN " + WalletContract.AccountEntry.COLUMN_KIND +
                            " INTEGER NOT NULL DEFAULT 0")
                }
                db.execSQL("UPDATE " + WalletContract.AccountEntry.TABLE_NAME +
                        " SET " + WalletContract.AccountEntry.COLUMN_KIND + " = " +
                        AccountItem.Kind.WALLET.value +
                        " WHERE " + WalletContract.AccountEntry._ID + " IN (" +
                        "SELECT " + WalletContract.AccountOperatingEntry._ID +
                        " FROM " + WalletContract.AccountOperatingEntry.TABLE_NAME +
                        " WHERE " + WalletContract.AccountOperatingEntry.COLUMN_DELETED_AT + " IS NULL)")
            }
            if (oldVersion < 77) {
                // v77: явная роль связки operation_link (нога валютного перевода / комиссия)
                // вместо вывода по system_kind счёта-источника (обсуждение — план "Б" по
                // docs/TODO_transfers.md, дальше появятся другие виды связок, которые в окне
                // операции нужно будет отображать иначе, а угадывать по счетам их будет
                // уже не с чем сравнивать).
                if (!columnExists(db, WalletContract.OperationLinkEntry.TABLE_NAME,
                        WalletContract.OperationLinkEntry.COLUMN_TYPE)) {
                    // Апгрейд из oldVersion>=71: колонки ещё нет — добавляем. Апгрейд из
                    // ОЧЕНЬ старой базы (oldVersion<71) уже завела таблицу целиком чуть выше
                    // (CreateOperationLink(db)) ТЕКУЩИМ телом, где type уже есть — здесь
                    // ALTER TABLE упал бы на "duplicate column name".
                    db.execSQL("ALTER TABLE " + WalletContract.OperationLinkEntry.TABLE_NAME +
                            " ADD COLUMN " + WalletContract.OperationLinkEntry.COLUMN_TYPE +
                            " INTEGER NOT NULL DEFAULT 0")
                }
                // Бэкфилл — единственное легитимное место вывода type из system_kind:
                // ровно момент превращения старого неявного состояния в новое явное. DEFAULT
                // уже поставил всем LEG (0); здесь донастраиваем на COMMISSION (1) те связки,
                // чья проводка списывается не с системной категории «Transfer».
                db.execSQL("UPDATE " + WalletContract.OperationLinkEntry.TABLE_NAME +
                        " SET " + WalletContract.OperationLinkEntry.COLUMN_TYPE + " = " +
                        OperationItem.LinkType.COMMISSION.value +
                        " WHERE " + WalletContract.OperationLinkEntry.COLUMN_TYPE + " = " +
                        OperationItem.LinkType.LEG.value +
                        " AND " + WalletContract.OperationLinkEntry.COLUMN_LINK_ID + " IN (" +
                        "SELECT o." + WalletContract.OperationEntry._ID +
                        " FROM " + WalletContract.OperationEntry.TABLE_NAME + " o" +
                        " JOIN " + WalletContract.AccountEntry.TABLE_NAME + " a" +
                        " ON a." + WalletContract.AccountEntry._ID + " = o." + WalletContract.OperationEntry.COLUMN_FROM +
                        " WHERE a." + WalletContract.AccountEntry.COLUMN_SYSTEM_KIND + " <> " +
                        AccountItem.SystemKind.TRANSFER.value + ")")
            }
            if (oldVersion < 78) {
                // v78: реальная находка на живом устройстве (2026-09-11) — более старая
                // версия WalletFillData.ResetIcons мягко удаляла ВСЕ иконки без разбора,
                // даже используемые живым счётом/валютой; icon_id оставался указывать на
                // теперь невидимую строку, и часть экранов подставляла вместо неё системную
                // иконку Android, не из каталога приложения (реальный отчёт: кошелёк
                // "Kenian", валюта "Хорватские куны" — не единственные пострадавшие).
                // ResetIcons сама больше так не делает (см. её javadoc), но уже испорченные
                // ссылки на уже пострадавших устройствах это не чинит — чинит здесь.
                WalletFillData.RepairOrphanedIconLinks(db, mContext)
            }
            if (oldVersion < 79) {
                // v79: правила повторяющихся операций — новая таблица, существующие не трогаем.
                // С v94 её содержимое переносится в шаблоны, а сама она удаляется.
                CreateRecurringOperation(db)
            }
            if (oldVersion < 80) {
                // v80: имя счёта уникально без учёта регистра, «ё» = «е» (AccountNames).
                migrateAccountNameIndex(db)
            }
            if (oldVersion < 81) {
                // v81: частота счетов на экране выбора (WalletDbLoader.LoadAccountUsage).
                createOperationAccountIndexes(db)
            }
            if (oldVersion < 82) {
                // v82: индексы на uuid ещё раз — базы, прошедшие v72 до того, как туда
                // добавили createUuidIndexes, остались без них, и pull искал каждую
                // строку полным сканом (34k операций — ANR посреди синка, 2026-10-25).
                createUuidIndexes(db)
            }
            if (oldVersion < 83) {
                // v83: одна операция на uuid (импорт выписки пишет операции с uuid = row_id).
                dedupeOperationUuids(db)
                createOperationUuidUnique(db)
            }
            if (oldVersion < 84) {
                // v84: один курс на дату в v_currency_conversion_rate (см. CreateViews).
                CreateViews(db)
                redirtyPrecisionLosses(db)
            }
            if (oldVersion < 85) {
                // v85: флаг «Показывать в эквиваленте» и признак общей строки (currency-ui-tweaks).
                addCurrencyFlagsV85(db, mContext)
            }
            if (oldVersion < 86) {
                // v86: признак происхождения иконки, иконки больше не отправляются (server-managed-icons).
                markIconOriginV86(db)
            }
            if (oldVersion < 87) {
                // v87: отметки загрузки синка с нуля (purge-synced-tombstones), данные не меняются.
                createSyncReloadSeen(db)
            }
            if (oldVersion < 88) {
                // v88: метка «из набора» (new-user-default-set), у существующих строк 0.
                addFromSeedV88(db)
            }
            if (oldVersion < 89) {
                // v89: капитальные активы (capital-assets) — account_asset, is_revaluation, перечит ledger.
                upgradeToCapitalAssetsV89(db)
            }
            if (oldVersion < 90) {
                // v90 (android-wallet#50): вернуть иконки с сервера, удалённые прежним «Удалить данные».
                reviveServerIconsV90(db, mContext)
            }
            if (oldVersion < 91) {
                // v91: долги (debts) — counterparty, account_debt, counterparty_contact, перечит ledger.
                upgradeToDebtsV91(db)
            }
            if (oldVersion < 92) {
                // v92 (openspec category-kind-income-expense): вид категории. Колонку не
                // заводим повторно — на апгрейде из очень старой базы (<72) её уже создал
                // rebuildTableWithoutInlineUnique(accountTableBody()) выше (тот же приём, что
                // у kind в шаге v76). Строки НЕ помечаются dirty и ни с кем не синхронизируются:
                // это изменение схемы, а не правка пользователя. Разметку существующих
                // категорий по операциям не вычисляем локально — её присылает сервер
                // (wallet-api, миграция 000041) через /sync/pull, иначе два устройства могли бы
                // разметить одну категорию по-разному (design D2).
                if (!columnExists(db, WalletContract.AccountEntry.TABLE_NAME,
                        WalletContract.AccountEntry.COLUMN_CATEGORY_KIND)) {
                    db.execSQL("ALTER TABLE " + WalletContract.AccountEntry.TABLE_NAME +
                            " ADD COLUMN " + WalletContract.AccountEntry.COLUMN_CATEGORY_KIND +
                            " INTEGER NOT NULL DEFAULT 2")
                }
            }
            if (oldVersion < 93) {
                // v93 (openspec currency-conversion-routes): currency_conversion — шаги маршрутов.
                // Таблица пуста у всех (ни один код-путь в неё не писал), поэтому пересоздаётся с
                // ограничениями num 1…3 и from <> to; кэш составных курсов, триггеры устаревания и
                // вьюхи (v_currency_conversion больше не подмешивает таблицу) — заново.
                createCurrencyConversionTable(db)
                createUuidIndex(db, WalletContract.CurrencyConversionEntry.TABLE_NAME)
                createDirtyTrigger(db, WalletContract.CurrencyConversionEntry.TABLE_NAME,
                        WalletContract.CurrencyConversionEntry.COLUMN_FROM_CURRENCY_ID,
                        WalletContract.CurrencyConversionEntry.COLUMN_TO_CURRENCY_ID,
                        WalletContract.CurrencyConversionEntry.COLUMN_NUM)
                createDerivedRatesTables(db)
                CreateViews(db)
                createDerivedRatesTriggers(db)
            }
            if (oldVersion < 94) {
                // v94 (openspec operation-templates): правила повторяющихся операций становятся
                // шаблонами с расписанием и одним шагом «остаток»; recurring_operation удаляется.
                migrateRecurringToTemplatesV94(db)
            }
            if (oldVersion < 95) {
                // v95 (openspec rates-clear-and-similar-filter): ключ курса — частичный
                // уникальный индекс вместо PK, см. rebuildRateTableWithoutPk.
                rebuildRateTableWithoutPk(db)
            }
            if (oldVersion < 96) {
                // v96 (openspec sync-operation-templates): шаблоны синкаются.
                upgradeTemplatesToSyncV96(db)
            }
            return
        }
        // Full recreate for pre-68 databases
        db.execSQL("DROP VIEW IF EXISTS v_operation_eq")
        db.execSQL("DROP VIEW IF EXISTS v_operation")
        db.execSQL("DROP VIEW IF EXISTS v_currency_conversion_rate")
        db.execSQL("DROP VIEW IF EXISTS v_currency_conversion")
        db.execSQL("DROP VIEW IF EXISTS v_account_operating")
        db.execSQL("DROP VIEW IF EXISTS v_account_expanse")
        db.execSQL("DROP TABLE IF EXISTS " + WalletContract.CurrencyConversionEntry.TABLE_NAME)
        db.execSQL("DROP TABLE IF EXISTS " + WalletContract.CurrencyPairRateEntry.TABLE_NAME)
        db.execSQL("DROP TABLE IF EXISTS " + WalletContract.CurrencyPairEntry.TABLE_NAME)
        db.execSQL("DROP TABLE IF EXISTS " + WalletContract.AccountOperatingEntry.TABLE_NAME)
        db.execSQL("DROP TABLE IF EXISTS " + WalletContract.OperationEntry.TABLE_NAME)
        db.execSQL("DROP TABLE IF EXISTS " + WalletContract.AccountEntry.TABLE_NAME)
        db.execSQL("DROP TABLE IF EXISTS " + WalletContract.CurrencyEntry.TABLE_NAME)
        db.execSQL("DROP TABLE IF EXISTS " + WalletContract.IconEntry.TABLE_NAME)
        onCreate(db)
    }

    /**
     * Связи проводок одной операции — см. [WalletContract.OperationLinkEntry].
     * ON DELETE CASCADE: удалили проводку — связь на неё не должна пережить её саму
     * (внешние ключи включены в [getWritableDatabase()]).
     */
    private fun CreateOperationLink(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS " + WalletContract.OperationLinkEntry.TABLE_NAME + " (\n" +
                WalletContract.OperationLinkEntry.COLUMN_MAIN_ID + " INTEGER NOT NULL, \n" +
                WalletContract.OperationLinkEntry.COLUMN_LINK_ID + " INTEGER NOT NULL, \n" +
                // v77 — явная роль связки вместо вывода по system_kind счёта-источника,
                // см. javadoc WalletContract.OperationLinkEntry.COLUMN_TYPE и шаг v77 в
                // onUpgrade ниже.
                WalletContract.OperationLinkEntry.COLUMN_TYPE + " INTEGER NOT NULL DEFAULT 0, \n" +
                SYNC_COLUMNS_DDL + ", \n" +
                " PRIMARY KEY (" + WalletContract.OperationLinkEntry.COLUMN_MAIN_ID + ", " +
                WalletContract.OperationLinkEntry.COLUMN_LINK_ID + "), \n" +
                " CONSTRAINT fk_operation_link_main FOREIGN KEY (" +
                WalletContract.OperationLinkEntry.COLUMN_MAIN_ID + ") REFERENCES " +
                WalletContract.OperationEntry.TABLE_NAME + " (" + WalletContract.OperationEntry._ID +
                ") ON DELETE CASCADE, \n" +
                " CONSTRAINT fk_operation_link_link FOREIGN KEY (" +
                WalletContract.OperationLinkEntry.COLUMN_LINK_ID + ") REFERENCES " +
                WalletContract.OperationEntry.TABLE_NAME + " (" + WalletContract.OperationEntry._ID +
                ") ON DELETE CASCADE);")
    }

    /**
     * v79 — правила повторяющихся операций. Только для цепочки миграций: на v94 строки
     * переносятся в шаблоны ([migrateRecurringToTemplatesV94]) и таблица удаляется.
     */
    private fun CreateRecurringOperation(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS " + WalletContract.RecurringOperationEntry.TABLE_NAME + " (\n" +
                WalletContract.RecurringOperationEntry._ID + " INTEGER PRIMARY KEY AUTOINCREMENT, \n" +
                WalletContract.RecurringOperationEntry.COLUMN_FROM + " INTEGER NOT NULL REFERENCES " +
                WalletContract.AccountEntry.TABLE_NAME + " (" + WalletContract.AccountEntry._ID + ") ON DELETE CASCADE, \n" +
                WalletContract.RecurringOperationEntry.COLUMN_TO + " INTEGER NOT NULL REFERENCES " +
                WalletContract.AccountEntry.TABLE_NAME + " (" + WalletContract.AccountEntry._ID + ") ON DELETE CASCADE, \n" +
                WalletContract.RecurringOperationEntry.COLUMN_AMOUNT + " DECIMAL(15,2) NOT NULL, \n" +
                WalletContract.RecurringOperationEntry.COLUMN_COMMENT + " TEXT NOT NULL DEFAULT '', \n" +
                WalletContract.RecurringOperationEntry.COLUMN_FREQUENCY + " INTEGER NOT NULL, \n" +
                WalletContract.RecurringOperationEntry.COLUMN_INTERVAL + " INTEGER NOT NULL DEFAULT 1, \n" +
                WalletContract.RecurringOperationEntry.COLUMN_WEEK_DAYS + " INTEGER NOT NULL DEFAULT 0, \n" +
                WalletContract.RecurringOperationEntry.COLUMN_START_DATE + " TEXT NOT NULL, \n" +
                WalletContract.RecurringOperationEntry.COLUMN_END_DATE + " TEXT, \n" +
                WalletContract.RecurringOperationEntry.COLUMN_IS_ACTIVE + " INTEGER NOT NULL DEFAULT 1, \n" +
                WalletContract.RecurringOperationEntry.COLUMN_LAST_DATE + " TEXT);")
    }

    /**
     * v94 — шаблоны операций и их шаги (openspec operation-templates, design D1).
     *
     * Расписание «всё или ничего»: без частоты нет ни дат, ни отметки последнего повтора,
     * с частотой обязательна дата начала (CHECK). Шаги — ON DELETE CASCADE на шаблон и
     * на счета. Физическое удаление счёта уносит шаблон целиком (спека «Удаление
     * шаблона») — триггер BEFORE DELETE на account: шаблон с одним оставшимся шагом
     * (например, без комиссии) был бы уже другим шаблоном.
     */
    private fun createOperationTemplateTables(db: SQLiteDatabase) {
        val t = WalletContract.OperationTemplateEntry
        val s = WalletContract.OperationTemplateStepEntry
        val account = WalletContract.AccountEntry.TABLE_NAME + " (" + WalletContract.AccountEntry._ID + ")"
        db.execSQL("CREATE TABLE IF NOT EXISTS " + t.TABLE_NAME + " (\n" +
                t._ID + " INTEGER PRIMARY KEY AUTOINCREMENT, \n" +
                t.COLUMN_UUID + " TEXT NOT NULL, \n" +
                t.COLUMN_NAME + " TEXT NOT NULL, \n" +
                t.COLUMN_COMMENT + " TEXT NOT NULL DEFAULT '', \n" +
                t.COLUMN_TOTAL_AMOUNT + " DECIMAL(15,2), \n" +
                t.COLUMN_FREQUENCY + " INTEGER, \n" +
                t.COLUMN_INTERVAL + " INTEGER NOT NULL DEFAULT 1, \n" +
                t.COLUMN_WEEK_DAYS + " INTEGER NOT NULL DEFAULT 0, \n" +
                t.COLUMN_START_DATE + " TEXT, \n" +
                t.COLUMN_END_DATE + " TEXT, \n" +
                t.COLUMN_IS_ACTIVE + " INTEGER NOT NULL DEFAULT 1, \n" +
                t.COLUMN_LAST_DATE + " TEXT, \n" +
                TEMPLATE_SYNC_COLUMNS_DDL + ", \n" +
                " CHECK ((" + t.COLUMN_FREQUENCY + " IS NULL AND " + t.COLUMN_START_DATE + " IS NULL AND " +
                t.COLUMN_END_DATE + " IS NULL AND " + t.COLUMN_LAST_DATE + " IS NULL) OR (" +
                t.COLUMN_FREQUENCY + " IS NOT NULL AND " + t.COLUMN_START_DATE + " IS NOT NULL)));")
        db.execSQL("CREATE TABLE IF NOT EXISTS " + s.TABLE_NAME + " (\n" +
                s._ID + " INTEGER PRIMARY KEY AUTOINCREMENT, \n" +
                s.COLUMN_UUID + " TEXT NOT NULL, \n" +
                s.COLUMN_TEMPLATE_ID + " INTEGER NOT NULL REFERENCES " + t.TABLE_NAME +
                " (" + t._ID + ") ON DELETE CASCADE, \n" +
                s.COLUMN_NUM + " INTEGER NOT NULL CHECK (" + s.COLUMN_NUM + " >= 1), \n" +
                s.COLUMN_FROM + " INTEGER NOT NULL REFERENCES " + account + " ON DELETE CASCADE, \n" +
                s.COLUMN_TO + " INTEGER NOT NULL REFERENCES " + account + " ON DELETE CASCADE, \n" +
                s.COLUMN_AMOUNT_MODE + " INTEGER NOT NULL CHECK (" + s.COLUMN_AMOUNT_MODE + " IN (0, 1, 2)), \n" +
                s.COLUMN_AMOUNT_VALUE + " DECIMAL(15,4), \n" +
                s.COLUMN_COMMENT + " TEXT NOT NULL DEFAULT '', \n" +
                s.COLUMN_COMMISSION_OF_NUM + " INTEGER, \n" +
                TEMPLATE_SYNC_COLUMNS_DDL + ");")
        createTemplateIndexes(db)
        db.execSQL("CREATE TRIGGER IF NOT EXISTS " + TRIGGER_TEMPLATE_ACCOUNT_DELETE +
                " BEFORE DELETE ON " + WalletContract.AccountEntry.TABLE_NAME + " BEGIN " +
                "DELETE FROM " + t.TABLE_NAME + " WHERE " + t._ID + " IN (SELECT " + s.COLUMN_TEMPLATE_ID +
                " FROM " + s.TABLE_NAME + " WHERE " + s.COLUMN_FROM + " = OLD." + WalletContract.AccountEntry._ID +
                " OR " + s.COLUMN_TO + " = OLD." + WalletContract.AccountEntry._ID + "); END")
    }

    /** Индексы шаблонов: `uuid` уникален, `(template_id, num)` — обычный (после слияния номера могут совпасть). */
    private fun createTemplateIndexes(db: SQLiteDatabase) {
        val t = WalletContract.OperationTemplateEntry
        val s = WalletContract.OperationTemplateStepEntry
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS " + t.TABLE_NAME + "_uuid ON " +
                t.TABLE_NAME + " (" + t.COLUMN_UUID + ")")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS " + s.TABLE_NAME + "_uuid ON " +
                s.TABLE_NAME + " (" + s.COLUMN_UUID + ")")
        db.execSQL("CREATE INDEX IF NOT EXISTS ix_" + s.TABLE_NAME + "_template_num ON " +
                s.TABLE_NAME + " (" + s.COLUMN_TEMPLATE_ID + ", " + s.COLUMN_NUM + ")")
    }

    /**
     * v96 (openspec sync-operation-templates, design D1): колонки синка `dirty`/`deleted_at`/
     * `updated_by_device` у обеих таблиц, триггеры отметки `dirty`, а у шага вместо
     * `UNIQUE(template_id, num)` — обычный индекс. SQLite не снимает UNIQUE через ALTER, поэтому
     * таблица шага пересобирается (образец — [rebuildRateTableWithoutPk]). Все существующие
     * шаблоны и шаги остаются `dirty = 1` и уходят на сервер первым синком. Идемпотентно: на
     * свежей базе и после v94 из очень старой версии таблицы уже в новом виде.
     */
    private fun upgradeTemplatesToSyncV96(db: SQLiteDatabase) {
        val t = WalletContract.OperationTemplateEntry
        val s = WalletContract.OperationTemplateStepEntry
        if (!columnExists(db, t.TABLE_NAME, t.COLUMN_DIRTY)) {
            db.execSQL("ALTER TABLE " + t.TABLE_NAME + " ADD COLUMN dirty INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE " + t.TABLE_NAME + " ADD COLUMN deleted_at INTEGER")
            db.execSQL("ALTER TABLE " + t.TABLE_NAME + " ADD COLUMN updated_by_device TEXT")
        }
        if (!columnExists(db, s.TABLE_NAME, s.COLUMN_DIRTY)) {
            val old = s.TABLE_NAME + "_pre_v96"
            val columns = TextUtils.join(", ", arrayOf(s._ID, s.COLUMN_UUID, s.COLUMN_TEMPLATE_ID,
                    s.COLUMN_NUM, s.COLUMN_FROM, s.COLUMN_TO, s.COLUMN_AMOUNT_MODE,
                    s.COLUMN_AMOUNT_VALUE, s.COLUMN_COMMENT, s.COLUMN_COMMISSION_OF_NUM))
            // RENAME переписывает и тела триггеров: триггер удаления счёта ссылался бы на старую
            // таблицу, которую мы тут же удаляем. createOperationTemplateTables создаёт его заново.
            db.execSQL("DROP TRIGGER IF EXISTS " + TRIGGER_TEMPLATE_ACCOUNT_DELETE)
            db.execSQL("ALTER TABLE " + s.TABLE_NAME + " RENAME TO " + old)
            // Индексы старой таблицы уезжают с ней под старым именем — освобождаем имя uuid-индекса.
            db.execSQL("DROP INDEX IF EXISTS " + s.TABLE_NAME + "_uuid")
            createOperationTemplateTables(db)
            db.execSQL("INSERT INTO " + s.TABLE_NAME + " (" + columns + ") SELECT " + columns + " FROM " + old)
            db.execSQL("DROP TABLE " + old)
        }
        createTemplateIndexes(db)
        createTemplateDirtyTriggers(db)
        // Прежняя версия не знала серверных таблиц шаблонов: курсор ledger мог уйти дальше их строк,
        // а push не отправлял ничего. Перечит потока и повторная отправка — один раз (design D9).
        if (mContext != null) {
            com.example.wallettransactions.AppSettings.setLedgerRereadPending(mContext, true)
            com.example.wallettransactions.AppSettings.setTemplatesRedirtyPending(mContext, true)
        }
    }

    private fun createTemplateDirtyTriggers(db: SQLiteDatabase) {
        createDirtyTrigger(db, WalletContract.OperationTemplateEntry.TABLE_NAME,
                WalletContract.OperationTemplateEntry._ID)
        createDirtyTrigger(db, WalletContract.OperationTemplateStepEntry.TABLE_NAME,
                WalletContract.OperationTemplateStepEntry._ID)
    }

    /**
     * v94: каждое правило `recurring_operation` (по `_id`) — шаблон с расписанием и одним
     * шагом «остаток» (design D6). `last_date` и `is_active` дословно, поэтому генератор
     * после обновления ничего не досоздаёт и не повторяет. Название — комментарий, иначе
     * имя «другой стороны» (категория у расхода, источник у дохода и перевода), иначе
     * «Повторяющаяся операция». Отката нет.
     */
    private fun migrateRecurringToTemplatesV94(db: SQLiteDatabase) {
        createOperationTemplateTables(db)
        val r = WalletContract.RecurringOperationEntry
        if (tableExists(db, r.TABLE_NAME)) {
            val fallbackName = mContext.getString(com.example.wallettransactions.R.string.template_migrated_name)
            db.rawQuery("SELECT r.*, af.name AS fr_name, at.name AS to_name," +
                    " EXISTS (SELECT 1 FROM account_operating o WHERE o._id = r.acc_fr_id) AS fr_wallet," +
                    " EXISTS (SELECT 1 FROM account_operating o WHERE o._id = r.acc_to_id) AS to_wallet" +
                    " FROM " + r.TABLE_NAME + " r" +
                    " LEFT JOIN account af ON af._id = r.acc_fr_id" +
                    " LEFT JOIN account at ON at._id = r.acc_to_id" +
                    " ORDER BY r._id", null).use { c ->
                while (c.moveToNext()) {
                    val comment = c.getString(c.getColumnIndexOrThrow(r.COLUMN_COMMENT)) ?: ""
                    val frWallet = c.getInt(c.getColumnIndexOrThrow("fr_wallet")) != 0
                    val toWallet = c.getInt(c.getColumnIndexOrThrow("to_wallet")) != 0
                    // «Другая сторона»: у расхода — категория-получатель, иначе — источник.
                    val otherName = if (frWallet && !toWallet) c.getString(c.getColumnIndexOrThrow("to_name"))
                            else c.getString(c.getColumnIndexOrThrow("fr_name"))
                    val name = when {
                        comment.isNotBlank() -> comment.trim()
                        !otherName.isNullOrBlank() -> otherName
                        else -> fallbackName
                    }

                    val t = WalletContract.OperationTemplateEntry
                    val cv = ContentValues()
                    cv.put(t.COLUMN_UUID, UUID.randomUUID().toString())
                    cv.put(t.COLUMN_NAME, name)
                    cv.put(t.COLUMN_COMMENT, "")
                    cv.put(t.COLUMN_TOTAL_AMOUNT, c.getString(c.getColumnIndexOrThrow(r.COLUMN_AMOUNT)))
                    for (col in arrayOf(r.COLUMN_FREQUENCY, r.COLUMN_INTERVAL, r.COLUMN_WEEK_DAYS,
                            r.COLUMN_START_DATE, r.COLUMN_END_DATE, r.COLUMN_IS_ACTIVE, r.COLUMN_LAST_DATE)) {
                        val i = c.getColumnIndexOrThrow(col)
                        if (c.isNull(i)) cv.putNull(col) else cv.put(col, c.getString(i))
                    }
                    val templateId = db.insertOrThrow(t.TABLE_NAME, null, cv)

                    val s = WalletContract.OperationTemplateStepEntry
                    val sv = ContentValues()
                    sv.put(s.COLUMN_UUID, UUID.randomUUID().toString())
                    sv.put(s.COLUMN_TEMPLATE_ID, templateId)
                    sv.put(s.COLUMN_NUM, 1)
                    sv.put(s.COLUMN_FROM, c.getInt(c.getColumnIndexOrThrow(r.COLUMN_FROM)))
                    sv.put(s.COLUMN_TO, c.getInt(c.getColumnIndexOrThrow(r.COLUMN_TO)))
                    sv.put(s.COLUMN_AMOUNT_MODE, 2)
                    sv.putNull(s.COLUMN_AMOUNT_VALUE)
                    sv.put(s.COLUMN_COMMENT, comment)
                    sv.putNull(s.COLUMN_COMMISSION_OF_NUM)
                    db.insertOrThrow(s.TABLE_NAME, null, sv)
                }
            }
        }
        db.execSQL("DROP TABLE IF EXISTS " + r.TABLE_NAME)
    }

    private fun CreateCategory_v_3(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE " + WalletContract.AccountEntry.TABLE_NAME + " (" + accountTableBody() + ");")

 /*  CREATE TABLE accounts (_id INTEGER PRIMARY KEY AUTOINCREMENT,
name TEXT NOT NULL, comment TEXT NOT NULL, icon_id INT NOT NULL,
CONSTRAINT fk_accounts_icon_id FOREIGN KEY (icon_id)
REFERENCES icons (_id));*/
    }

    companion object {


        @JvmField val LOG_TAG: String = WalletDbHelper::class.java.getSimpleName()
        // Видны DbInit: он сверяет версию файла, не открывая базу через helper.
        const val DATABASE_NAME = "wallet.db"

        const val DATABASE_VERSION = 96

        /** v96: колонки синка шаблонов; `uuid` у них уже есть с v94 (без DEFAULT). */
        private const val TEMPLATE_SYNC_COLUMNS_DDL = "dirty INTEGER NOT NULL DEFAULT 1, \n" +
                "deleted_at INTEGER, \n" +
                "updated_by_device TEXT"

        /** v94: физически удалённый счёт уносит ссылающиеся на него шаблоны целиком. */
        const val TRIGGER_TEMPLATE_ACCOUNT_DELETE = "operation_template_account_delete"

        // v72 (org/docs/TODO_mobile_sync.md, Фаза 3, п.1) — четыре колонки на каждой
        // синхронизируемой таблице, одинаковые везде: uuid (идентичность строки на
        // сервере — генерируется здесь же по умолчанию, СВЕЖИЕ CREATE TABLE могут
        // использовать DEFAULT-выражение; апгрейд существующей базы (см. onUpgrade)
        // так не может — ALTER TABLE ADD COLUMN в SQLite разрешает только константный
        // DEFAULT, поэтому там отдельный проход backfillUuid() построчно), dirty
        // (offline-outbox: 1 — строка ещё не отправлена на сервер; сбрасывает в 0
        // только сам синк-движок), deleted_at (мягкое удаление — tombstone едет как
        // обычное изменение, а не пропадает бесследно), updated_by_device
        // (диагностика — id устройства, применившего последнее изменение; не
        // участвует ни в одном решении о конфликте, ровно как на сервере updated_at).
        private const val SYNC_COLUMNS_DDL = "uuid TEXT NOT NULL DEFAULT (lower(hex(randomblob(16)))), \n" +
              "dirty INTEGER NOT NULL DEFAULT 1, \n" +
              "deleted_at INTEGER, \n" +
              "updated_by_device TEXT"

        /**
     * v80: имя счёта уникально по [AccountNames] (без учёта регистра, «ё» = «е»),
     * а не побайтово — то же правило, что у сервера. Индекс по выражению, а не по колонке.
     */
        private fun createAccountNameIndex(db: SQLiteDatabase) {
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS uq_account_name ON " +
                    WalletContract.AccountEntry.TABLE_NAME + " (" +
                    AccountNames.keySql(WalletContract.AccountEntry.COLUMN_NAME) +
                    ") WHERE " + WalletContract.AccountEntry.COLUMN_DELETED_AT + " IS NULL")
        }

        /**
     * v91 (openspec debts, design D1): имя контрагента уникально среди живых тем же ключом,
     * что у счёта, — как `uq_counterparty_name` на сервере (wallet-api 000036).
     */
        private fun createCounterpartyNameIndex(db: SQLiteDatabase) {
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS uq_counterparty_name ON " +
                    WalletContract.CounterpartyEntry.TABLE_NAME + " (" +
                    AccountNames.keySql(WalletContract.CounterpartyEntry.COLUMN_NAME) +
                    ") WHERE " + WalletContract.CounterpartyEntry.COLUMN_DELETED_AT + " IS NULL")
        }

        /**
     * Шаг v80: старый индекс сравнивал имена побайтово, так что «Кафе» и «кафе» могли
     * жить рядом. Перед новым индексом такие дубли переименовываются: первый по _id
     * остаётся, остальные получают « (2)», « (3)»… Триггер dirty пометит их к отправке.
     */
        @JvmStatic
        fun migrateAccountNameIndex(db: SQLiteDatabase) {
            db.execSQL("DROP INDEX IF EXISTS uq_account_name")
            // Сначала все живые ключи, потом дубли — новое имя « (2)» не должно совпасть
            // ни с одним существующим, даже с тем, что идёт в списке позже.
            val taken = HashSet<String>()
            val dupIds = ArrayList<Long>()
            val dupNames = ArrayList<String>()
            // Ключ — тем же SQL-выражением, что у индекса: иначе дубль, который увидит
            // CREATE UNIQUE INDEX, мог бы остаться нераспознанным и уронить апгрейд.
            val c = db.rawQuery("SELECT " + WalletContract.AccountEntry._ID + ", " +
                    WalletContract.AccountEntry.COLUMN_NAME + ", " +
                    AccountNames.keySql(WalletContract.AccountEntry.COLUMN_NAME) +
                    " FROM " + WalletContract.AccountEntry.TABLE_NAME +
                    " WHERE " + WalletContract.AccountEntry.COLUMN_DELETED_AT + " IS NULL" +
                    " ORDER BY " + WalletContract.AccountEntry._ID, null)
            try {
                while (c.moveToNext()) {
                    if (!taken.add(c.getString(2))) {
                        dupIds.add(c.getLong(0))
                        dupNames.add(c.getString(1))
                    }
                }
            } finally {
                c.close()
            }
            for (i in 0 until dupIds.size) {
                var candidate: String? = null
                var n = 2
                do {
                    candidate = dupNames.get(i) + " (" + n++ + ")"
                } while (!taken.add(AccountNames.key(db, candidate)))
                val cv = ContentValues()
                cv.put(WalletContract.AccountEntry.COLUMN_NAME, candidate)
                db.update(WalletContract.AccountEntry.TABLE_NAME, cv,
                        WalletContract.AccountEntry._ID + "=?", arrayOf<String>(dupIds.get(i).toString()))
            }
            createAccountNameIndex(db)
        }

        /** uuid без дефисов и регистра — так же его ищет pull (`SyncEngine.localUuid`). */
        private const val OPERATION_UUID_KEY = "lower(replace(uuid, '-', ''))"

        /**
     * v83 (openspec add-ai-statement-import, operation-identity): не больше одной
     * операции на uuid, живой или удалённой. На сервере `operation` —
     * `PRIMARY KEY (ledger_id, uuid)`, и две локальные строки с одним uuid
     * после синка расходятся с ним: на телефоне две траты, на сервере одна.
     * Индекс по выражению, а не по колонке: uuid лежит и с дефисами, и без.
     */
        fun createOperationUuidUnique(db: SQLiteDatabase) {
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS ux_operation_uuid ON " +
                    WalletContract.OperationEntry.TABLE_NAME + " (" + OPERATION_UUID_KEY + ")")
        }

        /**
     * Дубли uuid до [createOperationUuidUnique]: на uuid остаётся одна строка —
     * живая, если такая есть (с меньшим `_id`). Лишние помечаются удалёнными и
     * получают новый uuid: со старым их tombstone при синке удалил бы на сервере
     * ту единственную операцию, которую представляет оставшаяся строка.
     *
     * @return сколько строк сведено
     */
        fun dedupeOperationUuids(db: SQLiteDatabase): Int {
            val table = WalletContract.OperationEntry.TABLE_NAME
            val keys = ArrayList<String>()
            val c = db.rawQuery("SELECT " + OPERATION_UUID_KEY + " FROM " + table +
                    " GROUP BY 1 HAVING COUNT(*) > 1", null)
            try {
                while (c.moveToNext()) keys.add(c.getString(0))
            } finally {
                c.close()
            }
            var moved = 0
            val now: Long = System.currentTimeMillis()
            for (key in keys) {
                val rows = db.rawQuery("SELECT _id, deleted_at FROM " + table + " WHERE " + OPERATION_UUID_KEY +
                        " = ? ORDER BY deleted_at IS NOT NULL, _id", arrayOf<String>(key))
                try {
                    var first = true
                    while (rows.moveToNext()) {
                        if (first) {
                            first = false
                            continue
                        }
                        val cv = ContentValues()
                        cv.put(WalletContract.OperationEntry.COLUMN_UUID, UUID.randomUUID().toString())
                        cv.put(WalletContract.OperationEntry.COLUMN_DELETED_AT, if (rows.isNull(1)) now else rows.getLong(1))
                        cv.put(WalletContract.OperationEntry.COLUMN_DIRTY, 1)
                        db.update(table, cv, WalletContract.OperationEntry._ID + "=?",
                                arrayOf<String>(rows.getLong(0).toString()))
                        moved++
                    }
                } finally {
                    rows.close()
                }
            }
            if (moved > 0) Log.w(LOG_TAG, "v83: duplicate operation uuids resolved: " + moved)
            return moved
        }

        /**
     * v84: до этой версии push брал сумму и курс через `Cursor.getString()` по
     * REAL-колонке, а Android форматирует её как `"%g"` — 6 значащих цифр. На
     * сервер ушли 73792 вместо 73791.98, и веб считал остатки по искажённым суммам.
     * Строки, которые `%g` меняет, помечаются dirty: следующий синк отправит их
     * заново уже через `CAST AS TEXT` (SyncEngine.collectDirtyByTable). Остальные
     * ушли без потерь, их не трогаем.
     */
        fun redirtyPrecisionLosses(db: SQLiteDatabase) {
            val ops = redirtyWhere(db, WalletContract.OperationEntry.TABLE_NAME,
                    "amount <> CAST(printf('%g', amount) AS REAL)")
            val rates = redirtyWhere(db, WalletContract.CurrencyPairRateEntry.TABLE_NAME,
                    "rate <> CAST(printf('%g', rate) AS REAL)")
            if (ops + rates > 0) Log.w(LOG_TAG, "v84: re-push after precision loss: operations=" + ops + ", rates=" + rates)
        }

        /**
     * v85 (openspec currency-ui-tweaks, design D1/D2): `currency.show_in_equivalent`
     * (1 — валюта предлагается в пикерах эквивалента), `currency.is_shared` и
     * `currency_pair.is_shared` (1 — строка из общего справочника сервера).
     *
     * Только `ADD COLUMN` со значением по умолчанию, без `UPDATE` строк:
     * любой UPDATE поднял бы `dirty` через `trg_<table>_dirty` и отправил бы
     * весь справочник в push. Общие строки получат `is_shared = 1` от повторного
     * pull потока `reference` — поэтому его курсор сбрасывается в 0 (ledger не
     * трогаем: свои строки и так `is_shared = 0`).
     *
     * `columnExists` — апгрейд из очень старой базы (oldVersion &lt; 72) уже
     * пересобрал таблицы ТЕКУЩИМ телом с этими колонками (тот же случай, что v75/v76).
     */
        @JvmStatic
        fun addCurrencyFlagsV85(db: SQLiteDatabase, ctx: Context?) {
            addColumnIfMissing(db, WalletContract.CurrencyEntry.TABLE_NAME,
                    WalletContract.CurrencyEntry.COLUMN_SHOW_IN_EQUIVALENT, "INTEGER NOT NULL DEFAULT 1")
            addColumnIfMissing(db, WalletContract.CurrencyEntry.TABLE_NAME,
                    WalletContract.CurrencyEntry.COLUMN_IS_SHARED, "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, WalletContract.CurrencyPairEntry.TABLE_NAME,
                    WalletContract.CurrencyPairEntry.COLUMN_IS_SHARED, "INTEGER NOT NULL DEFAULT 0")
            if (ctx != null) com.example.wallettransactions.AppSettings.setReferenceSyncSeq(ctx, 0)
        }

        /**
     * v86 (openspec server-managed-icons, design п. 1): `icon.origin` — 0 «с сервера»,
     * 1 «своя». Иконки больше не уходят в push, поэтому ещё не отправленная (`dirty = 1`)
     * становится своей, остальные — с сервера; `dirty` у иконок обнуляется.
     *
     * Порядок и условия — из-за `trg_icon_dirty` (`WHEN NEW.dirty = OLD.dirty`):
     * первый UPDATE задевает только `dirty = 1` (триггер тогда ничего не меняет),
     * второй — только `dirty <> 0` (значение меняется, триггер молчит). Бланковый
     * `SET dirty = 0` пометил бы dirty все уже чистые строки.
     * `addColumnIfMissing` — апгрейд из базы &lt; 72 уже пересобрал `icon`
     * текущим телом с этой колонкой.
     */
        @JvmStatic
        fun markIconOriginV86(db: SQLiteDatabase) {
            val table = WalletContract.IconEntry.TABLE_NAME
            val origin = WalletContract.IconEntry.COLUMN_ORIGIN
            val dirty = WalletContract.IconEntry.COLUMN_DIRTY
            addColumnIfMissing(db, table, origin, "INTEGER NOT NULL DEFAULT 0")
            db.execSQL("UPDATE " + table + " SET " + origin + " = " + WalletContract.IconEntry.ORIGIN_LOCAL +
                    " WHERE " + dirty + " = 1")
            db.execSQL("UPDATE " + table + " SET " + dirty + " = 0 WHERE " + dirty + " <> 0")
        }

        /**
     * v90 (android-wallet#50, openspec fix-icon-reset-substitutes): прежний «Удалить данные»
     * с «Иконки» мягко удалял и иконки с сервера, а пересев заводил свои с теми же именами.
     * Иконки в push не уходят — на сервере они живы (`dirty = 1`: удаление только
     * локальное; tombstone из pull — `dirty = 0`, его не трогаем). Возвращаем их:
     * <ul>
     *   <li>живая своя с тем же именем и той же картинкой — та же иконка: её счета и валюты
     *   перевешиваются на серверную, своя мягко удаляется;</li>
     *   <li>своя с другой картинкой — переименовывается в «<имя> (своя)» ([OwnIconNames]);</li>
     *   <li>с тем же именем жива другая иконка с сервера — эта остаётся удалённой.</li>
     * </ul>
     * Возврат — `deleted_at = NULL, dirty = 0` одним UPDATE: `dirty` меняется 1→0,
     * `trg_icon_dirty` молчит. Затем [WalletFillData.RepairOrphanedIconLinks], как
     * v78: счета/валюты на удалённых иконках — на живую с тем же именем. Перевешенные строки
     * становятся dirty и уходят в push с тем же `icon_uuid`, что давал заместитель.
     */
        fun reviveServerIconsV90(db: SQLiteDatabase, context: Context) {
            val icon = WalletContract.IconEntry.TABLE_NAME
            val sameImage = ArrayList<LongArray>()   // {серверная, своя}
            val renameOwn = ArrayList<Long>()
            val revive = ArrayList<Long>()
            val takenByRevived = HashSet<String>()
            val c = db.rawQuery("SELECT s._id, s.name," +
                    " (SELECT o._id FROM " + icon + " o WHERE o.name = s.name AND o.deleted_at IS NULL LIMIT 1)," +
                    " (SELECT o.origin FROM " + icon + " o WHERE o.name = s.name AND o.deleted_at IS NULL LIMIT 1)," +
                    " (SELECT o.image = s.image FROM " + icon + " o WHERE o.name = s.name AND o.deleted_at IS NULL LIMIT 1)" +
                    " FROM " + icon + " s" +
                    " WHERE s.origin = " + WalletContract.IconEntry.ORIGIN_SERVER +
                    " AND s.deleted_at IS NOT NULL AND s.dirty = 1 ORDER BY s._id", null)
            try {
                while (c.moveToNext()) {
                    val server: Long = c.getLong(0)
                    var name = c.getString(1)
                    if (!takenByRevived.add(name)) continue // два удалённых с одним именем — первый
                    if (!c.isNull(2)) {
                        if (c.getInt(3) != WalletContract.IconEntry.ORIGIN_LOCAL) continue
                        if (c.getInt(4) == 1) sameImage.add(longArrayOf(server, c.getLong(2)))
                        else renameOwn.add(c.getLong(2))
                    }
                    revive.add(server)
                }
            } finally {
                c.close()
            }
            if (revive.isEmpty() && sameImage.isEmpty()) {
                WalletFillData.RepairOrphanedIconLinks(db, context)
                return
            }
            Log.i("WalletDbHelper", "v90: revive server icons " + revive.size +
                    ", drop own duplicates " + sameImage.size + ", rename own " + renameOwn.size)

            val now: Long = System.currentTimeMillis()
            for (pair in sameImage) {
                val args = arrayOf((pair[0]).toString(), (pair[1]).toString())
                // Только живые: удалённые и так невидимы, а UPDATE отправил бы их удаление повторно.
                db.execSQL("UPDATE " + WalletContract.AccountEntry.TABLE_NAME +
                        " SET icon_id = ? WHERE icon_id = ? AND deleted_at IS NULL", args)
                db.execSQL("UPDATE " + WalletContract.CurrencyEntry.TABLE_NAME +
                        " SET icon_id = ? WHERE icon_id = ? AND deleted_at IS NULL", args)
                db.execSQL("UPDATE " + icon + " SET deleted_at = ? WHERE _id = ?",
                        arrayOf<Any?>(now, pair[1]))
            }
            for (own in renameOwn) {
                var name: String? = null
                val n = db.rawQuery("SELECT name FROM " + icon + " WHERE _id = ?", arrayOf<String>(own.toString()))
                try {
                    if (n.moveToFirst()) name = n.getString(0)
                } finally {
                    n.close()
                }
                if (name == null) continue
                db.execSQL("UPDATE " + icon + " SET name = ? WHERE _id = ?",
                        arrayOf<Any?>(OwnIconNames.freeOwnName(db, name), own))
            }
            for (server in revive) {
                db.execSQL("UPDATE " + icon + " SET deleted_at = NULL, dirty = 0 WHERE _id = ?", arrayOf<Any?>(server))
            }
            WalletFillData.RepairOrphanedIconLinks(db, context)
        }

        /**
     * v88 (openspec new-user-default-set, design D3): `from_seed` у `account`,
     * `currency`, `currency_pair` — 1 у строк, заведённых из встроенного набора
     * и не тронутых пользователем. Только `ADD COLUMN` с 0: существующие строки (в том
     * числе прежний личный сид) из набора не считаются, и при подключении к кошельку ни одна
     * не удалится как нетронутая строка набора. Без `UPDATE` — иначе триггер
     * `trg_<table>_dirty` отправил бы все строки в push.
     */
        @JvmStatic
        fun addFromSeedV88(db: SQLiteDatabase) {
            addColumnIfMissing(db, WalletContract.AccountEntry.TABLE_NAME,
                    WalletContract.AccountEntry.COLUMN_FROM_SEED, "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, WalletContract.CurrencyEntry.TABLE_NAME,
                    WalletContract.CurrencyEntry.COLUMN_FROM_SEED, "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, WalletContract.CurrencyPairEntry.TABLE_NAME,
                    WalletContract.CurrencyPairEntry.COLUMN_FROM_SEED, "INTEGER NOT NULL DEFAULT 0")
        }

        private fun addColumnIfMissing(db: SQLiteDatabase, table: String, column: String, ddl: String) {
            if (columnExists(db, table, column)) return
            db.execSQL("ALTER TABLE " + table + " ADD COLUMN " + column + " " + ddl)
        }

        private fun redirtyWhere(db: SQLiteDatabase, table: String, lossCondition: String): Int {
            val cv = ContentValues()
            cv.put("dirty", 1)
            // dirty<>1: 0→1 — смена значения, триггер trg_<table>_dirty не вмешивается.
            return db.update(table, cv, "deleted_at IS NULL AND dirty<>1 AND " + lossCondition, null)
        }

        /**
     * Заполняет uuid для строк, уже существовавших до ALTER TABLE (см.
     * addSyncColumns) — генерирует новый случайный uuid на каждую найденную
     * строку. keyColumns — колонки первичного ключа (одна для таблиц с _id,
     * несколько для составного PK, см. currency_pair_rate/currency_conversion/
     * operation_link).
     */
        /**
     * Есть ли колонка в таблице — нужно шагу v75 (см. onUpgrade): апгрейд из ОЧЕНЬ
     * старой базы (oldVersion&lt;72) успевает пересобрать `account` веткой v72
     * (rebuildTableWithoutInlineUnique) уже ТЕКУЩИМ accountTableBody(), в котором
     * v75 добавил `system_kind` безусловно — то есть колонка там уже есть, и
     * последующий `ALTER TABLE ADD COLUMN` упал бы на "duplicate column name".
     */
        @JvmStatic
        fun tableExists(db: SQLiteDatabase, table: String): Boolean {
            val c = db.rawQuery("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?", arrayOf<String>(table))
            try {
                return c.moveToFirst()
            } finally {
                c.close()
            }
        }

        @JvmStatic
        fun columnExists(db: SQLiteDatabase, table: String, column: String): Boolean {
            val c = db.rawQuery("PRAGMA table_info(" + table + ")", null)
            try {
                val nameIdx = c.getColumnIndex("name")
                while (c.moveToNext()) {
                    if (column.equals(c.getString(nameIdx), ignoreCase = true)) return true
                }
                return false
            } finally {
                c.close()
            }
        }

        /**
     * v89 (openspec capital-assets, design п. 1) — признак капитального актива, см.
     * [WalletContract.AccountAssetEntry]. `IF NOT EXISTS` — вызывается и из
     * onCreate, и из шага v89.
     */
        fun CreateAccountAssetEntry(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS " + WalletContract.AccountAssetEntry.TABLE_NAME + " (\n" +
                    WalletContract.AccountAssetEntry._ID + " INTEGER PRIMARY KEY, \n" +
                    WalletContract.AccountAssetEntry.COLUMN_ASSET_TYPE + " INTEGER NOT NULL, \n" +
                    WalletContract.AccountAssetEntry.COLUMN_INCLUDE_IN_NET_WORTH + " INTEGER NOT NULL DEFAULT 1, \n" +
                    WalletContract.AccountAssetEntry.COLUMN_COMMENT + " TEXT NOT NULL DEFAULT '', \n" +
                    SYNC_COLUMNS_DDL + ",\n" +
                    " CONSTRAINT fk_account_asset_id FOREIGN KEY (" +
                    WalletContract.AccountAssetEntry._ID + ") REFERENCES " +
                    WalletContract.AccountEntry.TABLE_NAME + " (" + WalletContract.AccountEntry._ID + "));")
        }

        /**
     * v91 (openspec debts, design D1): `counterparty`, `account_debt` и локальная
     * `counterparty_contact`. `IF NOT EXISTS` — вызывается из onCreate, из шага
     * v91 и из [CreateViews] (вьюхи джойнят `account_debt`).
     */
        fun CreateDebtTables(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS " + WalletContract.CounterpartyEntry.TABLE_NAME + " (\n" +
                    WalletContract.CounterpartyEntry._ID + " INTEGER PRIMARY KEY AUTOINCREMENT, \n" +
                    WalletContract.CounterpartyEntry.COLUMN_NAME + " TEXT NOT NULL, \n" +
                    WalletContract.CounterpartyEntry.COLUMN_COMMENT + " TEXT NOT NULL DEFAULT '', \n" +
                    WalletContract.CounterpartyEntry.COLUMN_ICON_UUID + " TEXT, \n" +
                    WalletContract.CounterpartyEntry.COLUMN_IS_ARCHIVED + " INTEGER NOT NULL DEFAULT 0, \n" +
                    SYNC_COLUMNS_DDL + ");")
            db.execSQL("CREATE TABLE IF NOT EXISTS " + WalletContract.AccountDebtEntry.TABLE_NAME + " (\n" +
                    WalletContract.AccountDebtEntry._ID + " INTEGER PRIMARY KEY, \n" +
                    WalletContract.AccountDebtEntry.COLUMN_COUNTERPARTY_UUID + " TEXT NOT NULL, \n" +
                    WalletContract.AccountDebtEntry.COLUMN_COMMENT + " TEXT NOT NULL DEFAULT '', \n" +
                    WalletContract.AccountDebtEntry.COLUMN_DUE_DATE + " TEXT, \n" +
                    SYNC_COLUMNS_DDL + ",\n" +
                    " CONSTRAINT fk_account_debt_id FOREIGN KEY (" +
                    WalletContract.AccountDebtEntry._ID + ") REFERENCES " +
                    WalletContract.AccountEntry.TABLE_NAME + " (" + WalletContract.AccountEntry._ID + "));")
            db.execSQL("CREATE TABLE IF NOT EXISTS " + WalletContract.CounterpartyContactEntry.TABLE_NAME + " (\n" +
                    WalletContract.CounterpartyContactEntry.COLUMN_COUNTERPARTY_UUID + " TEXT PRIMARY KEY, \n" +
                    WalletContract.CounterpartyContactEntry.COLUMN_LOOKUP_KEY + " TEXT NOT NULL);")
            createCounterpartyNameIndex(db)
        }

        /**
     * Отметки загрузки синка с нуля (openspec purge-synced-tombstones, design п. 4):
     * пока поднят `AppSettings.isFullReloadPending`, каждая применённая
     * страница pull пишет сюда uuid своих строк (в нижнем регистре без дефисов —
     * локально uuid бывает в обоих написаниях, см. `SyncEngine.localUuid`).
     * Когда оба потока догнаны, синкнутые строки (`dirty = 0`) без отметки
     * удаляются, таблица очищается. Не синкается, без триггера dirty.
     * `IF NOT EXISTS` — вызывается и из onCreate, и из шага v87.
     */
        fun createSyncReloadSeen(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS " + SYNC_RELOAD_SEEN_TABLE +
                    " (tbl TEXT NOT NULL, uuid TEXT NOT NULL, PRIMARY KEY (tbl, uuid)) WITHOUT ROWID")
        }

        const val SYNC_RELOAD_SEEN_TABLE = "sync_reload_seen"
    }
}
