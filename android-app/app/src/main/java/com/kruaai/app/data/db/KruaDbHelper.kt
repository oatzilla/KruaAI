package com.kruaai.app.data.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Local Offline-First SQLite database for KruaAI v2.0:
 * - recipes (built-in + AI-generated + imported + user custom + nutrition macros)
 * - ingredient_prices (Thai market master price list + Pantry state)
 * - shopping_items (Smart aggregated market checklist)
 * - cook_logs (Cook Journal with ratings, dish photos & adjustment notes)
 * - meal_plans (Weekly Meal Planner: Mon-Sun × Breakfast/Lunch/Dinner)
 * - fridge_items (Smart Fridge Inventory & Expiry Tracker)
 */
class KruaDbHelper(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    companion object {
        const val DB_NAME = "kruaai.db"
        const val DB_VERSION = 2
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE recipes (
                id TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                subtitle TEXT NOT NULL DEFAULT '',
                cuisine TEXT NOT NULL,
                category TEXT NOT NULL,
                base_servings INTEGER NOT NULL DEFAULT 2,
                prep_minutes INTEGER NOT NULL DEFAULT 10,
                cook_minutes INTEGER NOT NULL DEFAULT 15,
                spice_level INTEGER NOT NULL DEFAULT 1,
                calories INTEGER NOT NULL DEFAULT 450,
                protein_g INTEGER NOT NULL DEFAULT 0,
                carbs_g INTEGER NOT NULL DEFAULT 0,
                fat_g INTEGER NOT NULL DEFAULT 0,
                sodium_mg INTEGER NOT NULL DEFAULT 0,
                source TEXT NOT NULL DEFAULT 'BUILTIN',
                source_url TEXT NOT NULL DEFAULT '',
                is_favorite INTEGER NOT NULL DEFAULT 0,
                photo_key TEXT NOT NULL DEFAULT 'dish_thai_stirfry',
                custom_photo_path TEXT,
                chef_tips TEXT NOT NULL DEFAULT '',
                ingredients_json TEXT NOT NULL DEFAULT '[]',
                steps_json TEXT NOT NULL DEFAULT '[]',
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE ingredient_prices (
                name TEXT PRIMARY KEY,
                market_zone TEXT NOT NULL,
                ref_unit TEXT NOT NULL,
                grams_per_ref REAL NOT NULL,
                ref_price_thb REAL NOT NULL,
                is_pantry_staple INTEGER NOT NULL DEFAULT 0,
                in_pantry_now INTEGER NOT NULL DEFAULT 0,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE shopping_items (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                market_zone TEXT NOT NULL,
                needed_amount REAL NOT NULL,
                unit TEXT NOT NULL,
                estimated_price_thb REAL NOT NULL DEFAULT 0,
                actual_price_thb REAL,
                source_recipes TEXT NOT NULL DEFAULT '',
                is_pantry_available INTEGER NOT NULL DEFAULT 0,
                is_checked INTEGER NOT NULL DEFAULT 0,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE cook_logs (
                id TEXT PRIMARY KEY,
                recipe_id TEXT NOT NULL,
                recipe_title TEXT NOT NULL,
                cooked_at INTEGER NOT NULL,
                servings_made INTEGER NOT NULL DEFAULT 2,
                rating INTEGER NOT NULL DEFAULT 5,
                actual_cost_thb REAL,
                photo_path TEXT,
                taste_notes TEXT NOT NULL DEFAULT '',
                adjustment_notes TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_cook_logs_recipe ON cook_logs(recipe_id, cooked_at DESC)")

        createV2Tables(db)
    }

    private fun createV2Tables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS meal_plans (
                id TEXT PRIMARY KEY,
                day_of_week INTEGER NOT NULL,
                meal_slot TEXT NOT NULL,
                recipe_id TEXT NOT NULL,
                recipe_title TEXT NOT NULL,
                servings INTEGER NOT NULL DEFAULT 2,
                notes TEXT NOT NULL DEFAULT '',
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS fridge_items (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                quantity REAL NOT NULL DEFAULT 1,
                unit TEXT NOT NULL DEFAULT 'แพ็ค',
                market_zone TEXT NOT NULL DEFAULT 'VEG_HERB',
                expires_at INTEGER NOT NULL,
                notes TEXT NOT NULL DEFAULT '',
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            runCatching { db.execSQL("ALTER TABLE recipes ADD COLUMN protein_g INTEGER NOT NULL DEFAULT 0") }
            runCatching { db.execSQL("ALTER TABLE recipes ADD COLUMN carbs_g INTEGER NOT NULL DEFAULT 0") }
            runCatching { db.execSQL("ALTER TABLE recipes ADD COLUMN fat_g INTEGER NOT NULL DEFAULT 0") }
            runCatching { db.execSQL("ALTER TABLE recipes ADD COLUMN sodium_mg INTEGER NOT NULL DEFAULT 0") }
            runCatching { db.execSQL("ALTER TABLE recipes ADD COLUMN source_url TEXT NOT NULL DEFAULT ''") }
            createV2Tables(db)
        }
    }
}
