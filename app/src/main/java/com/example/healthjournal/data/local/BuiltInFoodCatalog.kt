package com.example.healthjournal.data.local

/**
 * Versioned bilingual (EN/RU) constants source for the built-in staple food catalog.
 * Seeding is idempotent with stable IDs (`isUserAdded = false`) and preserves user-created
 * and cached online foods.
 */
object BuiltInFoodCatalog {

    const val CATALOG_VERSION: Int = 1

    private fun staple(
        id: String,
        name: String,
        nameRu: String,
        kcal: Double,
        protein: Double,
        carbs: Double,
        fat: Double,
        fiber: Double? = null,
        sugar: Double? = null,
        servingLabel: String? = null,
        servingLabelRu: String? = null,
        servingWeightG: Double? = null
    ) = FoodCatalogItem(
        id = id,
        name = name,
        nameRu = nameRu,
        kcalPer100g = kcal,
        proteinPer100g = protein,
        carbsPer100g = carbs,
        fatPer100g = fat,
        fiberPer100g = fiber,
        sugarPer100g = sugar,
        defaultServingLabel = servingLabel,
        defaultServingLabelRu = servingLabelRu,
        defaultServingWeightG = servingWeightG,
        isUserAdded = false,
        isSynced = true,
        syncStatus = "SYNCED"
    )

    val ITEMS: List<FoodCatalogItem> = listOf(
        staple("seeded_oats", "Oats", "Овсянка", 370.0, 13.0, 67.0, 7.0, fiber = 10.0, sugar = 1.0),
        staple("seeded_chicken_breast", "Chicken Breast", "Куриная грудка", 165.0, 31.0, 0.0, 3.6, fiber = 0.0, sugar = 0.0),
        staple("seeded_egg", "Egg", "Яйцо куриное", 143.0, 12.6, 0.7, 9.5, fiber = 0.0, sugar = 0.4, servingLabel = "1 egg", servingLabelRu = "1 яйцо", servingWeightG = 50.0),
        staple("seeded_rice", "White Rice (Dry)", "Рис белый (сухой)", 360.0, 7.0, 79.0, 0.6, fiber = 1.3, sugar = 0.1),
        staple("seeded_buckwheat", "Buckwheat (Dry)", "Гречка (сухая)", 343.0, 13.3, 71.5, 3.4, fiber = 10.0, sugar = 0.0),
        staple("seeded_apple", "Apple", "Яблоко", 52.0, 0.3, 13.8, 0.2, fiber = 2.4, sugar = 10.4, servingLabel = "1 medium", servingLabelRu = "1 среднее", servingWeightG = 180.0),
        staple("seeded_banana", "Banana", "Банан", 89.0, 1.1, 22.8, 0.3, fiber = 2.6, sugar = 12.2, servingLabel = "1 medium", servingLabelRu = "1 средний", servingWeightG = 120.0),
        staple("seeded_olive_oil", "Olive Oil", "Оливковое масло", 884.0, 0.0, 0.0, 100.0, fiber = 0.0, sugar = 0.0, servingLabel = "1 tbsp", servingLabelRu = "1 ст. л.", servingWeightG = 14.0),
        staple("seeded_milk", "Milk 2.5%", "Молоко 2.5%", 52.0, 2.8, 4.7, 2.5, fiber = 0.0, sugar = 4.7, servingLabel = "1 glass", servingLabelRu = "1 стакан", servingWeightG = 250.0),
        staple("seeded_cottage_cheese", "Cottage Cheese 5%", "Творог 5%", 121.0, 17.2, 1.8, 5.0, fiber = 0.0, sugar = 1.8),
        staple("seeded_whole_wheat_bread", "Whole Wheat Bread", "Хлеб цельнозерновой", 247.0, 13.0, 41.0, 3.4, fiber = 7.0, sugar = 4.3, servingLabel = "1 slice", servingLabelRu = "1 ломтик", servingWeightG = 35.0),
        staple("seeded_greek_yogurt", "Greek Yogurt", "Греческий йогурт", 66.0, 9.0, 3.6, 1.5, fiber = 0.0, sugar = 3.2),
        staple("seeded_salmon", "Salmon", "Лосось", 208.0, 20.4, 0.0, 13.4, fiber = 0.0, sugar = 0.0),
        staple("seeded_avocado", "Avocado", "Авокадо", 160.0, 2.0, 8.5, 14.7, fiber = 6.7, sugar = 0.7, servingLabel = "1/2 fruit", servingLabelRu = "1/2 плода", servingWeightG = 75.0),
        staple("seeded_potato", "Potato", "Картофель", 77.0, 2.0, 17.5, 0.1, fiber = 2.2, sugar = 0.8),
        staple("seeded_pasta", "Pasta (Dry)", "Макароны (сухие)", 371.0, 13.0, 74.7, 1.5, fiber = 3.2, sugar = 2.7),
        staple("seeded_almonds", "Almonds", "Миндаль", 579.0, 21.2, 21.6, 49.9, fiber = 12.5, sugar = 4.4, servingLabel = "1 handful", servingLabelRu = "1 горсть", servingWeightG = 28.0),
        staple("seeded_beef_lean", "Lean Beef", "Говядина постная", 187.0, 26.0, 0.0, 9.0, fiber = 0.0, sugar = 0.0)
    )
}

object FoodCatalogSeeder {
    suspend fun seed(dao: FoodCatalogDao) {
        dao.insertAll(BuiltInFoodCatalog.ITEMS)
    }
}
