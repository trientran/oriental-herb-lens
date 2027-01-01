package com.uri.lee.dl.core.training

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ResearchTest {

    private val labels = List(4) { "Species $it" }
    private val plan = ResearchPlan(
        scenarios = listOf(Scenario(ScenarioKind.ClassIncremental, 2)),
        strategies = listOf(Strategy.Naive, Strategy.Prototypes),
        seeds = listOf(1, 2),
        options = TrainingOptions(classBalanced = true, maxEpochs = 20),
    )

    private fun datasets() = listOf("a", "b").map { EmbeddedDataset(it, labels, clusters(4, 20, 8, 0.3f)) }

    @Test
    fun runsEveryCombinationForEveryBackbone() {
        val progress = mutableListOf<ResearchProgress>()
        val results = ResearchSession.runAll(datasets(), plan, { RunContext("Test", "test", it, labels) }, onProgress = { progress += it })

        assertEquals(10, progress.size) // 4 runs and a final model, per backbone
        // One header, then 2 backbones × 4 runs
        assertEquals(1 + 8, results.csv.getValue("runs.csv").trim().lines().size)
        assertEquals(setOf("a", "b"), results.models.keys)
    }

    @Test
    fun archiveHoldsResultsAndStandaloneModels() {
        val results = ResearchSession.runAll(datasets().take(1), plan, { RunContext("Test", "test", it, labels) })
        val zip = ResearchArchive.build(results, mapOf("a" to identityBackbone(8)), labels, "readme")

        assertEquals("readme", StoredZip.read(zip, "README.txt")!!.decodeToString())
        assertTrue(StoredZip.read(zip, "results/steps.csv")!!.decodeToString().startsWith("device,"))
        val model = StoredZip.read(zip, "models/a/model.tflite")!!
        // The model's own labels survive being packed in the archive
        assertEquals(labels, TfliteExport.labels(model))
    }

    @Test
    fun resumedSessionSkipsWhatWasDoneAndGivesTheSameRows() {
        val context = { b: String -> RunContext("Test", "test", b, labels) }
        val full = ResearchSession(datasets(), plan, context)
        val all = mutableListOf<ResearchProgress>()
        while (full.hasNext()) all += full.next()

        val done = all.take(3).map { it.key }.toSet()
        val resumed = ResearchSession(datasets(), plan, context, done = done)
        assertEquals(3, resumed.jobsDone)
        assertEquals(full.totalJobs, resumed.totalJobs)
        val rest = mutableListOf<ResearchProgress>()
        while (resumed.hasNext()) rest += resumed.next()

        assertEquals(all.drop(3).map { it.key }, rest.map { it.key })
        // Rows don't depend on what ran before (time and memory columns aside)
        val before = (all[3] as ResearchProgress.Run).rows.getValue("runs.csv").split(',').take(12)
        val after = (rest[0] as ResearchProgress.Run).rows.getValue("runs.csv").split(',').take(12)
        assertEquals(before, after)
    }

    @Test
    fun studyTrainsWithoutAPenaltyAndRecordsIt() {
        val study = plan.copy(options = ResearchPlan.OPTIONS.copy(maxEpochs = 5))
        assertEquals(0f, ResearchPlan().options.l2)
        // A resumed session must not fall back to the app's own penalty
        assertEquals(0f, ResearchFormats.decodePlan(ResearchFormats.encodePlan(study)).options.l2)
        val csv = ResearchSession.runAll(datasets().take(1), study, { RunContext("Test", "test", it, labels) }).csv.getValue("runs.csv").trim().lines()
        val column = csv[0].split(',').indexOf("l2")
        assertTrue(csv.drop(1).all { it.split(',')[column] == "0" })
    }

    @Test
    fun planAndEmbeddingsSurviveSaving() {
        val saved = ResearchPlan(
            scenarios = listOf(Scenario(ScenarioKind.StageIncremental, 2), Scenario(ScenarioKind.ClassIncremental)),
            strategies = listOf(Strategy.LwF, Strategy.Replay(20)),
            options = TrainingOptions(classBalanced = true, hiddenUnits = 100, learningRate = 0.005f),
            split = SplitSettings(0.8f, 0.1f),
        )
        assertEquals(saved, ResearchFormats.decodePlan(ResearchFormats.encodePlan(saved)))

        val examples = clusters(3, 4, 8, 0.3f)
        val back = ResearchFormats.decodeEmbeddings(ResearchFormats.encodeEmbeddings(examples))
        assertEquals(examples.map { it.label }, back.map { it.label })
        assertTrue(examples.zip(back).all { (a, b) -> a.embedding.contentEquals(b.embedding) })
    }

    @Test
    fun aSeedPicksTheSamePhotosOnEveryPlatform() {
        // Each example's embedding is its number, so the plan shows which photos went where
        val examples = List(210) { Example(floatArrayOf(it.toFloat()), it / 10) }
        val text = listOf(1, 2, 10).joinToString("|") { seed ->
            val random = kotlin.random.Random(seed)
            val split = DataSplit.of(examples, random, SplitSettings(0.85f, 0.15f), test = examples.take(1))
            val plan = ScenarioPlan.of(split, 21, Scenario(ScenarioKind.DataIncremental), random)
            val classes = ScenarioPlan.of(split, 21, Scenario(ScenarioKind.ClassIncremental), random)
            (plan.steps + classes.steps).joinToString(";") { s -> (s.train + s.validation).joinToString(",") { it.embedding[0].toInt().toString() } }
        }
        var hash = 17
        for (c in text) hash = hash * 31 + c.code
        assertEquals(-620102528, hash)
    }
}
