package com.example.healthjournal.data

import com.example.healthjournal.data.local.GoalDao
import com.example.healthjournal.data.local.GoalEntity
import com.example.healthjournal.domain.MeasurementField
import com.example.healthjournal.domain.ValidateEatDiary
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map

/** Per-profile daily Eat Diary nutrition and hydration targets stored canonically in metric. */
data class DailyNutritionGoals(
    val calorieKcal: Int = GoalsRepository.DEFAULT_CALORIES_DAILY_TARGET_KCAL,
    val proteinG: Double = GoalsRepository.DEFAULT_PROTEIN_DAILY_TARGET_G,
    val carbsG: Double = GoalsRepository.DEFAULT_CARBS_DAILY_TARGET_G,
    val fatG: Double = GoalsRepository.DEFAULT_FAT_DAILY_TARGET_G,
    val waterMl: Int = GoalsRepository.DEFAULT_WATER_DAILY_TARGET_ML
)

/**
 * Thin persistence facade for Body Analytics, Workouts, and Eat Diary goal targets,
 * mirroring [BodyMeasurementRepository] conventions. Writes stamp `lastModified`
 * so the sync snapshot merge can resolve conflicts newest-wins.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GoalsRepository(
    private val dao: GoalDao,
    private val activeProfile: ActiveProfileProvider
) {

    /** Reactive feed backing the chart's goal-line rendering. */
    val goals: Flow<List<GoalEntity>> =
        activeProfile.activeProfileId.flatMapLatest { dao.observeAll(it) }

    /** Reactive weekly workout target per profile, defaulting to [DEFAULT_WORKOUT_WEEKLY_TARGET]. */
    val workoutWeeklyTarget: Flow<Int> = goals.map { list ->
        list.firstOrNull { it.parameterId == WORKOUT_WEEKLY_TARGET }
            ?.target?.toInt()
            ?.coerceIn(MIN_WORKOUT_WEEKLY_TARGET, MAX_WORKOUT_WEEKLY_TARGET)
            ?: DEFAULT_WORKOUT_WEEKLY_TARGET
    }

    /** Reactive daily nutrition & hydration targets for the active profile. */
    val dailyNutritionGoals: Flow<DailyNutritionGoals> = goals.map(::toDailyNutritionGoals)

    suspend fun getAll(): List<GoalEntity> = getAll(activeProfile.currentProfileId())

    suspend fun getAll(profileId: String): List<GoalEntity> = dao.getAll(profileId)

    suspend fun getDailyNutritionGoals(
        profileId: String = activeProfile.currentProfileId()
    ): DailyNutritionGoals = toDailyNutritionGoals(dao.getAll(profileId))

    suspend fun setGoal(field: MeasurementField, target: Double) {
        val profileId = activeProfile.currentProfileId()
        dao.upsertGoal(
            GoalEntity(
                parameterId = field.name,
                target = target,
                lastModified = System.currentTimeMillis(),
                profileId = profileId
            )
        )
    }

    suspend fun setWorkoutWeeklyTarget(target: Int) {
        require(target in MIN_WORKOUT_WEEKLY_TARGET..MAX_WORKOUT_WEEKLY_TARGET) {
            "Weekly workout target must be between $MIN_WORKOUT_WEEKLY_TARGET and $MAX_WORKOUT_WEEKLY_TARGET"
        }
        val profileId = activeProfile.currentProfileId()
        dao.upsertGoal(
            GoalEntity(
                parameterId = WORKOUT_WEEKLY_TARGET,
                target = target.toDouble(),
                lastModified = System.currentTimeMillis(),
                profileId = profileId
            )
        )
    }

    suspend fun setDailyNutritionGoals(goals: DailyNutritionGoals) {
        require(goals.calorieKcal in 1..ValidateEatDiary.MAX_DAILY_CALORIE_GOAL_KCAL) {
            "Calorie goal must be in 1..${ValidateEatDiary.MAX_DAILY_CALORIE_GOAL_KCAL}"
        }
        require(goals.proteinG > 0.0 && goals.proteinG <= ValidateEatDiary.MAX_DAILY_MACRO_GOAL_G) {
            "Protein goal must be in (0, ${ValidateEatDiary.MAX_DAILY_MACRO_GOAL_G}]"
        }
        require(goals.carbsG > 0.0 && goals.carbsG <= ValidateEatDiary.MAX_DAILY_MACRO_GOAL_G) {
            "Carbs goal must be in (0, ${ValidateEatDiary.MAX_DAILY_MACRO_GOAL_G}]"
        }
        require(goals.fatG > 0.0 && goals.fatG <= ValidateEatDiary.MAX_DAILY_MACRO_GOAL_G) {
            "Fat goal must be in (0, ${ValidateEatDiary.MAX_DAILY_MACRO_GOAL_G}]"
        }
        require(goals.waterMl in 1..ValidateEatDiary.MAX_DAILY_WATER_GOAL_ML) {
            "Water goal must be in 1..${ValidateEatDiary.MAX_DAILY_WATER_GOAL_ML}"
        }
        val profileId = activeProfile.currentProfileId()
        val now = System.currentTimeMillis()
        val updates = listOf(
            CALORIES_DAILY_TARGET_KCAL to goals.calorieKcal.toDouble(),
            PROTEIN_DAILY_TARGET_G to goals.proteinG,
            CARBS_DAILY_TARGET_G to goals.carbsG,
            FAT_DAILY_TARGET_G to goals.fatG,
            WATER_DAILY_TARGET_ML to goals.waterMl.toDouble()
        )
        updates.forEach { (key, value) ->
            dao.upsertGoal(
                GoalEntity(
                    parameterId = key,
                    target = value,
                    lastModified = now,
                    profileId = profileId
                )
            )
        }
    }

    suspend fun clearGoal(parameterId: String) {
        dao.deleteById(activeProfile.currentProfileId(), parameterId)
    }

    /** Per-profile wipe used by the sync snapshot prune step. */
    suspend fun clearAll(profileId: String) {
        dao.clear(profileId)
    }

    private fun toDailyNutritionGoals(list: List<GoalEntity>): DailyNutritionGoals {
        val byKey = list.associateBy { it.parameterId }
        val calories = byKey[CALORIES_DAILY_TARGET_KCAL]?.target?.toInt()
            ?.takeIf { it in 1..ValidateEatDiary.MAX_DAILY_CALORIE_GOAL_KCAL }
            ?: DEFAULT_CALORIES_DAILY_TARGET_KCAL
        val protein = byKey[PROTEIN_DAILY_TARGET_G]?.target
            ?.takeIf { it > 0.0 && it <= ValidateEatDiary.MAX_DAILY_MACRO_GOAL_G }
            ?: DEFAULT_PROTEIN_DAILY_TARGET_G
        val carbs = byKey[CARBS_DAILY_TARGET_G]?.target
            ?.takeIf { it > 0.0 && it <= ValidateEatDiary.MAX_DAILY_MACRO_GOAL_G }
            ?: DEFAULT_CARBS_DAILY_TARGET_G
        val fat = byKey[FAT_DAILY_TARGET_G]?.target
            ?.takeIf { it > 0.0 && it <= ValidateEatDiary.MAX_DAILY_MACRO_GOAL_G }
            ?: DEFAULT_FAT_DAILY_TARGET_G
        val water = byKey[WATER_DAILY_TARGET_ML]?.target?.toInt()
            ?.takeIf { it in 1..ValidateEatDiary.MAX_DAILY_WATER_GOAL_ML }
            ?: DEFAULT_WATER_DAILY_TARGET_ML
        return DailyNutritionGoals(calories, protein, carbs, fat, water)
    }

    companion object {
        const val WORKOUT_WEEKLY_TARGET = "WORKOUT_WEEKLY_TARGET"
        const val DEFAULT_WORKOUT_WEEKLY_TARGET = 4
        const val MIN_WORKOUT_WEEKLY_TARGET = 1
        const val MAX_WORKOUT_WEEKLY_TARGET = 14

        const val CALORIES_DAILY_TARGET_KCAL = "CALORIES_DAILY_TARGET_KCAL"
        const val PROTEIN_DAILY_TARGET_G = "PROTEIN_DAILY_TARGET_G"
        const val CARBS_DAILY_TARGET_G = "CARBS_DAILY_TARGET_G"
        const val FAT_DAILY_TARGET_G = "FAT_DAILY_TARGET_G"
        const val WATER_DAILY_TARGET_ML = "WATER_DAILY_TARGET_ML"

        const val DEFAULT_CALORIES_DAILY_TARGET_KCAL = 2000
        const val DEFAULT_PROTEIN_DAILY_TARGET_G = 120.0
        const val DEFAULT_CARBS_DAILY_TARGET_G = 220.0
        const val DEFAULT_FAT_DAILY_TARGET_G = 70.0
        const val DEFAULT_WATER_DAILY_TARGET_ML = 2000
    }
}
