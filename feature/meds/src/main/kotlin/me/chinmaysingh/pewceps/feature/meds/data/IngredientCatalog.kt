package me.chinmaysingh.pewceps.feature.meds.data

import android.content.Context
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The bundled ingredient catalogue (`assets/ingredients.json`): about 140 common supplement and vitamin ingredients,
 * each with its default unit, the Health Connect field when there is one, and the IU factor for vitamins A, D and E.
 * Seeded into the `ingredient` table; a higher asset [Catalog.version] rewrites the bundled rows, custom rows stay.
 */
object IngredientCatalog {
    @Serializable
    data class Catalog(val version: Int, val ingredients: List<Entry>)

    @Serializable
    data class Entry(
        val id: String,
        val name: String,
        val unit: String,
        val hc: String? = null,
        val iuMcg: Double? = null,
        val aliases: List<String> = emptyList(),
    )

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String): Catalog = json.decodeFromString(Catalog.serializer(), text)

    fun load(context: Context): Catalog = parse(context.assets.open("ingredients.json").bufferedReader().use { it.readText() })

    /** Writes the bundled rows when the stored catalogue is older than [catalog]. Safe to call on every open. */
    fun seed(db: SupportSQLiteDatabase, catalog: Catalog) {
        val stored = db.query("SELECT IFNULL(MAX(catalog_version), 0) FROM ingredient WHERE custom = 0").use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
        if (stored >= catalog.version) return
        db.beginTransaction()
        try {
            catalog.ingredients.forEach { e ->
                db.execSQL(
                    "INSERT OR REPLACE INTO ingredient (id, name, aliases, default_unit, hc_field, iu_mcg, custom, catalog_version) " +
                        "VALUES (?, ?, ?, ?, ?, ?, 0, ?)",
                    arrayOf<Any?>(e.id, e.name, e.aliases.joinToString("|"), e.unit, e.hc, e.iuMcg, catalog.version),
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Seeds the catalogue each time the database opens (a no-op once it is current). */
    class Seeder(private val context: Context) : RoomDatabase.Callback() {
        override fun onOpen(db: SupportSQLiteDatabase) = seed(db, load(context))
    }
}
