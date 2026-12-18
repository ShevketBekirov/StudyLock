package com.studylock.parental

import kotlin.random.Random

enum class TaskType {
    SWEDISH,
    ADDITION,
    MULTIPLICATION,
    EQUATION
}

data class StudyTask(
    val type: TaskType,
    val categoryLabel: String,
    val question: String,
    val hint: String,
    val options: List<String>?, // non-null for multiple choice (Swedish)
    val correctAnswer: String
)

data class SwedishWord(
    val sv: String,
    val ru: String,
    val tier: Int // 1 = 6-10 yrs, 2 = 11-13 yrs, 3 = 14-18 yrs
)

object TaskGenerator {

    private val swedishWords = listOf(
        // Tier 1 (6-10)
        SwedishWord("ett äpple", "яблоко", 1),
        SwedishWord("en hund", "собака", 1),
        SwedishWord("en katt", "кошка", 1),
        SwedishWord("vatten", "вода", 1),
        SwedishWord("en sol", "солнце", 1),
        SwedishWord("blå", "синий", 1),
        SwedishWord("röd", "красный", 1),
        SwedishWord("grön", "зелёный", 1),
        SwedishWord("en bok", "книга", 1),
        SwedishWord("ett hus", "дом", 1),
        SwedishWord("en skola", "школа", 1),
        SwedishWord("bröd", "хлеб", 1),
        SwedishWord("mjölk", "молоко", 1),
        SwedishWord("en vän", "друг", 1),
        SwedishWord("tid", "время", 1),
        SwedishWord("en dag", "день", 1),
        SwedishWord("en natt", "ночь", 1),
        SwedishWord("stor", "большой", 1),
        SwedishWord("liten", "маленький", 1),
        SwedishWord("bra", "хороший", 1),
        SwedishWord("varm", "тёплый", 1),
        SwedishWord("kall", "холодный", 1),
        SwedishWord("ett träd", "дерево", 1),
        SwedishWord("en fågel", "птица", 1),
        SwedishWord("en fisk", "рыба", 1),
        SwedishWord("mat", "еда", 1),
        SwedishWord("ett bord", "стол", 1),
        SwedishWord("en stol", "стул", 1),
        SwedishWord("snö", "снег", 1),
        SwedishWord("regn", "дождь", 1),

        // Tier 2 (11-13)
        SwedishWord("att springa", "бежать", 2),
        SwedishWord("att läsa", "читать", 2),
        SwedishWord("att skriva", "писать", 2),
        SwedishWord("att förstå", "понимать", 2),
        SwedishWord("att lyssna", "слушать", 2),
        SwedishWord("att lära sig", "учиться", 2),
        SwedishWord("snabb", "быстрый", 2),
        SwedishWord("långsam", "медленный", 2),
        SwedishWord("viktig", "важный", 2),
        SwedishWord("rolig", "весёлый", 2),
        SwedishWord("svår", "трудный", 2),
        SwedishWord("lätt", "лёгкий", 2),
        SwedishWord("ett fönster", "окно", 2),
        SwedishWord("en nyckel", "ключ", 2),
        SwedishWord("pengar", "деньги", 2),
        SwedishWord("arbete", "работа", 2),
        SwedishWord("en resa", "путешествие", 2),
        SwedishWord("ett språk", "язык", 2),
        SwedishWord("historia", "история", 2),
        SwedishWord("framtiden", "будущее", 2),
        SwedishWord("hälsa", "здоровье", 2),
        SwedishWord("väder", "погода", 2),
        SwedishWord("sommar", "лето", 2),
        SwedishWord("vinter", "зима", 2),
        SwedishWord("höst", "осень", 2),
        SwedishWord("vår", "весна", 2),
        SwedishWord("en stad", "город", 2),
        SwedishWord("ett land", "страна", 2),
        SwedishWord("en fråga", "вопрос", 2),
        SwedishWord("ett svar", "ответ", 2),
        SwedishWord("alltid", "всегда", 2),
        SwedishWord("aldrig", "никогда", 2),
        SwedishWord("ibland", "иногда", 2),
        SwedishWord("tillsammans", "вместе", 2),
        SwedishWord("ensam", "один / одинокий", 2),

        // Tier 3 (14-18)
        SwedishWord("en utmaning", "вызов / трудность", 3),
        SwedishWord("självständighet", "самостоятельность", 3),
        SwedishWord("ansvar", "ответственность", 3),
        SwedishWord("att utvecklas", "развиваться", 3),
        SwedishWord("att påverka", "влиять", 3),
        SwedishWord("ett samhälle", "общество", 3),
        SwedishWord("miljö", "окружающая среда", 3),
        SwedishWord("kunskap", "знание", 3),
        SwedishWord("erfarenhet", "опыт", 3),
        SwedishWord("en möjlighet", "возможность", 3),
        SwedishWord("ett beslut", "решение", 3),
        SwedishWord("en åsikt", "мнение", 3),
        SwedishWord("ett samband", "взаимосвязь", 3),
        SwedishWord("en fördel", "преимущество", 3),
        SwedishWord("en nackdel", "недостаток", 3),
        SwedishWord("att jämföra", "сравнивать", 3),
        SwedishWord("att lösa", "решать (задачу)", 3),
        SwedishWord("att förklara", "объяснять", 3),
        SwedishWord("att undvika", "избегать", 3),
        SwedishWord("att uppnå", "достигать", 3),
        SwedishWord("noggrann", "внимательный / тщательный", 3),
        SwedishWord("nyfiken", "любопытный", 3),
        SwedishWord("pålitlig", "надёжный", 3),
        SwedishWord("tålamod", "терпение", 3),
        SwedishWord("framgång", "успех", 3),
        SwedishWord("ett mål", "цель", 3),
        SwedishWord("vetenskap", "наука", 3),
        SwedishWord("frihet", "свобода", 3),
        SwedishWord("rättvisa", "справедливость", 3),
        SwedishWord("trygghet", "безопасность", 3),
        SwedishWord("en känsla", "чувство", 3),
        SwedishWord("ett minne", "воспоминание", 3),
        SwedishWord("en dröm", "мечта", 3),
        SwedishWord("sanning", "правда", 3),
        SwedishWord("en lögn", "ложь", 3),
        SwedishWord("förtroende", "доверие", 3),
        SwedishWord("samarbete", "сотрудничество", 3),
        SwedishWord("förändring", "изменение", 3),
        SwedishWord("betydelse", "значение", 3),
        SwedishWord("skillnad", "разница", 3),
        SwedishWord("anledning", "причина", 3),
        SwedishWord("resultat", "результат", 3),
        SwedishWord("bevis", "доказательство", 3),
        SwedishWord("uppmärksamhet", "внимание", 3),
        SwedishWord("självförtroende", "уверенность в себе", 3)
    )

    fun generateSession(prefs: PrefsManager): List<StudyTask> {
        val enabledTypes = mutableListOf<TaskType>()
        if (prefs.enableSwedish) enabledTypes.add(TaskType.SWEDISH)
        if (prefs.enableAddition) enabledTypes.add(TaskType.ADDITION)
        if (prefs.enableMultiplication) enabledTypes.add(TaskType.MULTIPLICATION)
        if (prefs.enableEquations) enabledTypes.add(TaskType.EQUATION)

        if (enabledTypes.isEmpty()) {
            enabledTypes.addAll(TaskType.entries)
        }

        val count = prefs.tasksPerSession
        val age = prefs.childAge
        val tasks = mutableListOf<StudyTask>()

        // Ensure variety across enabled types
        for (i in 0 until count) {
            val type = if (i < enabledTypes.size) {
                enabledTypes[i]
            } else {
                enabledTypes.random()
            }
            tasks.add(generateTask(type, age))
        }

        return tasks.shuffled()
    }

    private fun generateTask(type: TaskType, age: Int): StudyTask {
        return when (type) {
            TaskType.SWEDISH -> generateSwedishTask(age)
            TaskType.ADDITION -> generateAdditionTask(age)
            TaskType.MULTIPLICATION -> generateMultiplicationTask(age)
            TaskType.EQUATION -> generateEquationTask(age)
        }
    }

    private fun generateSwedishTask(age: Int): StudyTask {
        val maxTier = when {
            age <= 10 -> 1
            age <= 13 -> 2
            else -> 3
        }
        val minTier = when {
            age <= 10 -> 1
            age <= 13 -> 1
            else -> 2
        }

        val pool = swedishWords.filter { it.tier in minTier..maxTier }
        val target = pool.random()
        val distractors = swedishWords
            .filter { it.sv != target.sv && it.ru != target.ru }
            .shuffled()
            .take(3)

        val askSvToRu = Random.nextBoolean()
        return if (askSvToRu) {
            val options = (distractors.map { it.ru } + target.ru).shuffled()
            StudyTask(
                type = TaskType.SWEDISH,
                categoryLabel = "Шведский язык ($age лет)",
                question = "Как переводится слово:\n«${target.sv}»?",
                hint = "Выберите правильный перевод",
                options = options,
                correctAnswer = target.ru
            )
        } else {
            val options = (distractors.map { it.sv } + target.sv).shuffled()
            StudyTask(
                type = TaskType.SWEDISH,
                categoryLabel = "Шведский язык ($age лет)",
                question = "Как по-шведски:\n«${target.ru}»?",
                hint = "Выберите правильное слово",
                options = options,
                correctAnswer = target.sv
            )
        }
    }

    private fun generateAdditionTask(age: Int): StudyTask {
        val (expr, ans) = when {
            age <= 8 -> {
                val a = Random.nextInt(3, 25)
                val b = Random.nextInt(3, 25)
                "$a + $b = ?" to (a + b)
            }
            age <= 11 -> {
                val a = Random.nextInt(35, 250)
                val b = Random.nextInt(25, 250)
                "$a + $b = ?" to (a + b)
            }
            age <= 13 -> {
                if (Random.nextBoolean()) {
                    val a = Random.nextInt(120, 890)
                    val b = Random.nextInt(120, 890)
                    "$a + $b = ?" to (a + b)
                } else {
                    val a = -Random.nextInt(15, 95)
                    val b = Random.nextInt(20, 150)
                    "($a) + $b = ?" to (a + b)
                }
            }
            age <= 15 -> {
                when (Random.nextInt(3)) {
                    0 -> {
                        val a = Random.nextInt(240, 999)
                        val b = Random.nextInt(240, 999)
                        val c = Random.nextInt(50, 300)
                        "$a + $b + $c = ?" to (a + b + c)
                    }
                    1 -> {
                        val a = -Random.nextInt(45, 250)
                        val b = Random.nextInt(80, 450)
                        "$a + $b = ?" to (a + b)
                    }
                    else -> {
                        val a = Random.nextInt(350, 1450)
                        val b = Random.nextInt(250, 1250)
                        "$a + $b = ?" to (a + b)
                    }
                }
            }
            else -> {
                val a = Random.nextInt(500, 2500)
                val b = Random.nextInt(400, 2500)
                val c = Random.nextInt(150, 900)
                "$a + $b - $c = ?" to (a + b - c)
            }
        }

        return StudyTask(
            type = TaskType.ADDITION,
            categoryLabel = "Сложение ($age лет)",
            question = expr,
            hint = "Введите число",
            options = null,
            correctAnswer = ans.toString()
        )
    }

    private fun generateMultiplicationTask(age: Int): StudyTask {
        val (expr, ans) = when {
            age <= 8 -> {
                val a = Random.nextInt(2, 6)
                val b = Random.nextInt(2, 9)
                "$a × $b = ?" to (a * b)
            }
            age <= 11 -> {
                val a = Random.nextInt(4, 13)
                val b = Random.nextInt(4, 13)
                "$a × $b = ?" to (a * b)
            }
            age <= 13 -> {
                val a = Random.nextInt(11, 26)
                val b = Random.nextInt(4, 15)
                "$a × $b = ?" to (a * b)
            }
            age <= 15 -> {
                if (Random.nextInt(3) == 0) {
                    val a = -Random.nextInt(6, 16)
                    val b = Random.nextInt(11, 24)
                    "($a) × $b = ?" to (a * b)
                } else {
                    val a = Random.nextInt(12, 34)
                    val b = Random.nextInt(11, 24)
                    "$a × $b = ?" to (a * b)
                }
            }
            else -> {
                if (Random.nextBoolean()) {
                    val a = Random.nextInt(15, 45)
                    val b = Random.nextInt(13, 35)
                    "$a × $b = ?" to (a * b)
                } else {
                    val a = -Random.nextInt(12, 28)
                    val b = Random.nextInt(12, 28)
                    "($a) × $b = ?" to (a * b)
                }
            }
        }

        return StudyTask(
            type = TaskType.MULTIPLICATION,
            categoryLabel = "Умножение ($age лет)",
            question = expr,
            hint = "Введите число",
            options = null,
            correctAnswer = ans.toString()
        )
    }

    private fun generateEquationTask(age: Int): StudyTask {
        val (expr, xVal) = when {
            age <= 8 -> {
                val x = Random.nextInt(2, 18)
                val a = Random.nextInt(2, 15)
                val b = x + a
                "x + $a = $b" to x
            }
            age <= 11 -> {
                if (Random.nextBoolean()) {
                    val x = Random.nextInt(2, 15)
                    val a = Random.nextInt(2, 10)
                    "${a}x = ${a * x}" to x
                } else {
                    val x = Random.nextInt(10, 35)
                    val a = Random.nextInt(4, 18)
                    "x - $a = ${x - a}" to x
                }
            }
            age <= 13 -> {
                val x = Random.nextInt(2, 15)
                val a = Random.nextInt(2, 8)
                val b = Random.nextInt(2, 20)
                if (Random.nextBoolean()) {
                    "${a}x + $b = ${a * x + b}" to x
                } else {
                    "${a}x - $b = ${a * x - b}" to x
                }
            }
            age <= 15 -> {
                when (Random.nextInt(3)) {
                    0 -> {
                        // ax + b = cx + d
                        val x = Random.nextInt(-8, 15).let { if (it == 0) 4 else it }
                        val c = Random.nextInt(2, 6)
                        val a = c + Random.nextInt(1, 5)
                        val b = Random.nextInt(3, 20)
                        val d = a * x + b - c * x
                        val rhs = if (d >= 0) "${c}x + $d" else "${c}x - ${-d}"
                        "${a}x + $b = $rhs" to x
                    }
                    1 -> {
                        // k(x - m) = n
                        val x = Random.nextInt(-5, 16).let { if (it == 0) 6 else it }
                        val k = Random.nextInt(2, 7)
                        val m = Random.nextInt(1, 10)
                        val n = k * (x - m)
                        "$k(x - $m) = $n" to x
                    }
                    else -> {
                        // ax - b = c
                        val x = Random.nextInt(-6, 18).let { if (it == 0) 5 else it }
                        val a = Random.nextInt(3, 9)
                        val b = Random.nextInt(5, 25)
                        "${a}x - $b = ${a * x - b}" to x
                    }
                }
            }
            else -> {
                // a(bx + c) = dx + e
                val x = Random.nextInt(-10, 12).let { if (it == 0) 3 else it }
                val a = Random.nextInt(2, 5)
                val b = Random.nextInt(2, 4)
                val c = Random.nextInt(-7, 8).let { if (it == 0) 2 else it }
                val d = Random.nextInt(1, a * b)
                val e = a * (b * x + c) - d * x
                val inner = if (c >= 0) "${b}x + $c" else "${b}x - ${-c}"
                val rhs = if (e >= 0) "${d}x + $e" else "${d}x - ${-e}"
                "$a($inner) = $rhs" to x
            }
        }

        return StudyTask(
            type = TaskType.EQUATION,
            categoryLabel = "Уравнение ($age лет)",
            question = "Найдите x:\n$expr",
            hint = "Введите значение x",
            options = null,
            correctAnswer = xVal.toString()
        )
    }
}
