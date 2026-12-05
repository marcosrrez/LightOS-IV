package com.lightos.iv.protocol

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * The owner's 6-month protocol: what they eat, how they move and what they check each day.
 * Their own plan, written once and set in LightOS's voice. Nothing here is advice from LightOS.
 */
object Plan {
    const val DAYS = 180

    /** The eating window, in minutes after midnight. */
    const val OPENS = 11 * 60
    const val CLOSES = 19 * 60

    const val IDENTITY = "I am an athlete who fuels with soluble fiber and lean protein, and never misses twice."
    const val GOAL = "Total cholesterol under 199 mg/dL"
    const val GOAL_MG_DL = 199
    const val FUEL = "Dairy-free, beef-free, pork-free, rich in soluble fiber · 130–160 g protein a day"

    data class Meal(val id: String, val name: String, val short: String, val about: String, val portion: String)

    val meals = listOf(
        Meal(
            "oats", "Oats, soy and egg white bowl", "Oats bowl", "Soluble fiber and soy protein",
            "1 cup rolled oats cooked in unsweetened soy milk, 1 tbsp ground flaxseed, ½ cup berries and 1 oz walnuts. " +
                "With 1 cup liquid egg whites and 2 whole eggs scrambled in olive oil. About 62 g protein.",
        ),
        Meal(
            "chicken", "Chicken, black bean and avocado bowl", "Chicken bowl", "High protein and viscous fiber",
            "7 oz grilled or roasted chicken breast, ¾ cup rinsed black beans, sautéed bell peppers and onions, " +
                "salsa and ½ sliced avocado. About 68 g protein.",
        ),
        Meal(
            "salmon", "Salmon, lentil and greens plate", "Salmon plate", "Omega-3 and lentils",
            "7 oz baked salmon fillet, ¾ cup cooked brown or green lentils, 2 cups spinach and cherry tomatoes, " +
                "1 tbsp extra-virgin olive oil and fresh lemon. About 64 g protein.",
        ),
        Meal(
            "turkey", "Turkey and white bean herb skillet", "Turkey skillet", "Lean poultry and cannellini",
            "7 oz lean ground or sliced turkey breast simmered with ¾ cup cannellini beans, garlic, diced tomatoes, " +
                "wilted spinach and 1 tbsp olive oil. About 66 g protein.",
        ),
        Meal(
            "tuna", "Tuna or sardine chickpea salad", "Sardine salad", "No-cook omega-3 and chickpeas",
            "2 cans wild sardines or tuna packed in olive oil, ¾ cup chickpeas, arugula, cucumber, lemon juice " +
                "and 1 oz sliced almonds. About 60 g protein.",
        ),
    )

    fun meal(id: String?): Meal = meals.firstOrNull { it.id == id } ?: meals.first()

    data class Day(val first: String, val second: String, val note: String? = null)

    private fun week(
        mon: Pair<String, String>, tue: Pair<String, String>, wed: Pair<String, String>, thu: Pair<String, String>,
        fri: Pair<String, String>, sat: Pair<String, String>, sun: Pair<String, String>, sunNote: String,
    ) = mapOf(
        DayOfWeek.MONDAY to Day(mon.first, mon.second),
        DayOfWeek.TUESDAY to Day(tue.first, tue.second),
        DayOfWeek.WEDNESDAY to Day(wed.first, wed.second),
        DayOfWeek.THURSDAY to Day(thu.first, thu.second),
        DayOfWeek.FRIDAY to Day(fri.first, fri.second),
        DayOfWeek.SATURDAY to Day(sat.first, sat.second),
        DayOfWeek.SUNDAY to Day(sun.first, sun.second, sunNote),
    )

    /** Four weeks that repeat, from the day the protocol started. */
    private val rotation = listOf(
        week(
            "oats" to "salmon", "chicken" to "salmon", "tuna" to "turkey", "chicken" to "turkey",
            "oats" to "salmon", "tuna" to "chicken", "salmon" to "chicken",
            "A one-meal day is an option: at 5 PM, double salmon, 1 cup lentils and a large olive-oil salad. Or the usual two.",
        ),
        week(
            "chicken" to "turkey", "tuna" to "turkey", "oats" to "salmon", "chicken" to "salmon",
            "tuna" to "chicken", "oats" to "turkey", "chicken" to "salmon",
            "A one-meal day is an option: at 5 PM, double chicken, 1 cup black beans, avocado and greens. Or the usual two.",
        ),
        week(
            "oats" to "salmon", "chicken" to "salmon", "tuna" to "turkey", "oats" to "chicken",
            "chicken" to "salmon", "tuna" to "turkey", "turkey" to "salmon",
            "A one-meal day is an option: at 5 PM, double turkey, 1 cup white beans and roasted broccoli. Or the usual two.",
        ),
        week(
            "tuna" to "turkey", "oats" to "turkey", "chicken" to "salmon", "tuna" to "salmon",
            "oats" to "chicken", "chicken" to "turkey", "salmon" to "turkey",
            "A one-meal day is an option: at 5 PM, double salmon, 1 cup lentils and roasted vegetables. Or the usual two.",
        ),
    )

    fun day(rotationWeek: Int, dow: DayOfWeek): Day = rotation[(rotationWeek - 1).coerceIn(0, 3)].getValue(dow)

    data class Workout(val kind: String, val minutes: String, val title: String, val short: String, val about: String, val steps: List<String>)

    private val strength = { about: String, steps: List<String> ->
        Workout("Strength", "20 min", "Kettlebell and bodyweight circuit", "Kettlebell circuit", about, steps)
    }

    val workouts: Map<DayOfWeek, Workout> = mapOf(
        DayOfWeek.MONDAY to strength(
            "3 or 4 rounds, 60 s rest between them. Crisp hip hinge.",
            listOf(
                "Goblet squats, 12, three seconds down",
                "Push-ups or incline push-ups, 10 to 15",
                "Two-hand swings, 20: snap the hips, keep the spine neutral",
                "Kettlebell rows, 12 each arm",
            ),
        ),
        DayOfWeek.TUESDAY to Workout(
            "Zone 2", "45 min", "Easy Zone 2 ride", "Zone 2 ride",
            "Conversational pace, 60–70% of max heart rate. A fasted morning ride is optional.",
            listOf(
                "40 to 50 minutes steady, flat or rolling",
                "Breathe through your nose, or speak in full sentences",
                "Water and zero-sugar electrolytes",
            ),
        ),
        DayOfWeek.WEDNESDAY to Workout(
            "Recovery", "20–30 min", "Active recovery or an easy walk", "Easy walk",
            "Low-stress movement, and the evening kitchen reset.",
            listOf(
                "A 20 to 30 minute walk outside, or light hip and upper-back mobility",
                "Evening: the 30-minute kitchen reset, lentils and a sheet pan of protein",
            ),
        ),
        DayOfWeek.THURSDAY to strength(
            "3 or 4 rounds, 60 s rest between them. Keep 2 or 3 reps in reserve.",
            listOf(
                "Goblet squats, 12",
                "Push-ups, 10 to 15",
                "Two-hand swings, 20",
                "Kettlebell rows, 12 each arm",
            ),
        ),
        DayOfWeek.FRIDAY to Workout(
            "Zone 2", "45 min", "Easy Zone 2 ride", "Zone 2 ride",
            "Conversational pace, for burning visceral fat.",
            listOf(
                "40 to 50 minutes of steady spinning",
                "A smooth 80 to 90 rpm, without hard efforts",
            ),
        ),
        DayOfWeek.SATURDAY to Workout(
            "Recovery", "20–30 min", "Rest or a casual walk", "Rest",
            "Let the body and nervous system recover.",
            listOf("A full rest day, or a relaxed 20 to 30 minute walk"),
        ),
        DayOfWeek.SUNDAY to Workout(
            "Zone 2", "45 min", "Easy Zone 2 ride and the weekly reset", "Zone 2 ride",
            "Steady aerobic time, then Sunday’s batch prep.",
            listOf(
                "40 to 50 minutes, a comfortable conversational ride",
                "Evening: the 30-minute kitchen reset, lentils on and protein in the oven",
            ),
        ),
    )

    const val SMALL_MOVE = "Put on your shoes and do one round of swings and push-ups, or 10 minutes on the bike."
    const val SMALL_MEAL = "A can of black beans or wild sardines, olive oil and greens. Done in three minutes."

    data class Check(val id: String, val title: String)

    /** The four things checked each day, in the order of the day. */
    val checks = listOf(
        Check("fasting", "Eating window kept"),
        Check("movement", "Moved"),
        Check("meal1", "Meal 1"),
        Check("meal2", "Meal 2"),
    )

    data class Item(val id: String, val text: String)

    val prep = listOf(
        Item("prep_lentils", "Simmer 1½ cups dry lentils in broth or water: 20 minutes, 4 or 5 servings"),
        Item("prep_sheetpan", "Roast 2–3 lb chicken breast and 2 salmon fillets at 400°F with olive oil and garlic: 18 minutes"),
        Item("prep_cue", "Leave the kettlebell by the bike or the door for tomorrow morning"),
    )

    data class Aisle(val name: String, val items: List<String>)

    /** Kept word for word: a ticked item is remembered by its words. */
    val groceries = listOf(
        Aisle(
            "Lean protein, no beef or pork",
            listOf(
                "3 lbs boneless skinless chicken breast",
                "1.5–2 lbs wild salmon fillets",
                "1.5 lbs lean turkey breast or ground turkey",
                "3–4 cans wild sardines or tuna in olive oil",
                "1 carton liquid egg whites + 1 dozen eggs",
            ),
        ),
        Aisle(
            "Soluble fiber",
            listOf(
                "Dry brown or green lentils",
                "Canned black beans, cannellini beans & chickpeas",
                "Old-fashioned rolled oats & ground flaxseed",
                "Unsweetened soy milk",
            ),
        ),
        Aisle(
            "Produce and good fats",
            listOf(
                "Spinach, arugula & broccoli",
                "Bell peppers, onions, cucumbers, tomatoes & lemons",
                "Avocados & fresh/frozen berries",
                "Extra-virgin olive oil, raw walnuts & almonds",
            ),
        ),
    )

    data class Milestone(val id: String, val period: String, val title: String, val about: String)

    val milestones = listOf(
        Milestone(
            "m1", "Month 1 · weeks 1–4", "Lock the rhythm",
            "Keep the 11 to 7 window and the five movement days a week. Ignore the scale’s day-to-day water weight.",
        ),
        Milestone(
            "m2", "Month 2 · weeks 5–8", "Add a little",
            "A heavier kettlebell, a fourth round, or 5 to 10 more minutes on the bike.",
        ),
        Milestone(
            "m3", "Month 3 · week 12", "First lipid panel",
            "A fasting test of total cholesterol, LDL, HDL and triglycerides with your doctor, to see it under 199.",
        ),
        Milestone(
            "m4", "Months 4–6 · weeks 13–24", "Keep it going",
            "Hold the two-meal base. Adjust protein or legume portions only if fat loss stalls for three weeks or more.",
        ),
    )

    /** Where [date] falls in a protocol that started on [start]. Days before the start count as day 1. */
    data class Place(val day: Int, val week: Int, val rotationWeek: Int, val month: Int)

    fun place(start: LocalDate, date: LocalDate): Place {
        val day = maxOf(1, ChronoUnit.DAYS.between(start, date).toInt() + 1)
        val week = (day - 1) / 7 + 1
        return Place(day, week, (week - 1) % 4 + 1, minOf(6, (day - 1) / 30 + 1))
    }
}
