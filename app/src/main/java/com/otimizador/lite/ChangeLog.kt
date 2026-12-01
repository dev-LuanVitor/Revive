package com.otimizador.lite

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** Uma alteração feita pelo Revive. */
class Change(
    val id: Long,
    val session: Long,
    val ts: Long,
    val pkg: String,
    val label: String,
    val action: String,
    val prev: String,
    val applied: String,
    val result: String,
    val reversible: Boolean,
    val status: String // ACTIVE, RESTORED, CHANGED (mudou depois), FAILED, DONE (não reversível), REPLACED
)

/** Histórico em SQLite puro (sem Room): leve e sem dependências. */
class ChangeLog(ctx: Context) : SQLiteOpenHelper(ctx.applicationContext, "revive.db", null, 1) {

    private val cols = "id, session, ts, pkg, label, action, prev, applied, result, reversible, status"

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE changes (id INTEGER PRIMARY KEY AUTOINCREMENT, session INTEGER, ts INTEGER, " +
                "pkg TEXT, label TEXT, action TEXT, prev TEXT, applied TEXT, result TEXT, reversible INTEGER, status TEXT)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    @Synchronized
    fun add(
        session: Long, pkg: String, label: String, action: String, prev: String, applied: String,
        result: String, reversible: Boolean, status: String
    ): Long {
        val cv = ContentValues()
        cv.put("session", session)
        cv.put("ts", System.currentTimeMillis())
        cv.put("pkg", pkg)
        cv.put("label", label)
        cv.put("action", action)
        cv.put("prev", prev)
        cv.put("applied", applied)
        cv.put("result", result)
        cv.put("reversible", if (reversible) 1 else 0)
        cv.put("status", status)
        return writableDatabase.insert("changes", null, cv)
    }

    @Synchronized
    fun setStatus(id: Long, status: String) {
        val cv = ContentValues()
        cv.put("status", status)
        writableDatabase.update("changes", cv, "id = ?", arrayOf(id.toString()))
    }

    /** Marca como substituídas as alterações ativas da mesma ação e alvo (uma nova alteração as encobre). */
    @Synchronized
    fun replaceActive(action: String, pkg: String) {
        val cv = ContentValues()
        cv.put("status", "REPLACED")
        writableDatabase.update("changes", cv, "action = ? AND pkg = ? AND status = 'ACTIVE'", arrayOf(action, pkg))
    }

    /** Marca como esvaziada a lixeira de uma sessão (o arquivo não existe mais). */
    @Synchronized
    fun markPurged(applied: String) {
        val cv = ContentValues()
        cv.put("status", "PURGED")
        writableDatabase.update(
            "changes", cv, "action = 'FILE_TRASH' AND applied = ? AND status = 'ACTIVE'", arrayOf(applied)
        )
    }

    @Synchronized
    fun recent(limit: Int): List<Change> =
        read("SELECT $cols FROM changes WHERE status != 'REPLACED' ORDER BY id DESC LIMIT $limit")

    @Synchronized
    fun active(): List<Change> =
        read("SELECT $cols FROM changes WHERE reversible = 1 AND status = 'ACTIVE' ORDER BY id DESC")

    private fun read(sql: String): List<Change> {
        val out = ArrayList<Change>()
        val c = readableDatabase.rawQuery(sql, null)
        try {
            while (c.moveToNext()) {
                out.add(
                    Change(
                        c.getLong(0), c.getLong(1), c.getLong(2), c.getString(3), c.getString(4),
                        c.getString(5), c.getString(6), c.getString(7), c.getString(8),
                        c.getInt(9) == 1, c.getString(10)
                    )
                )
            }
        } finally {
            c.close()
        }
        return out
    }
}
