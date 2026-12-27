package de.flkaiser.audioanalyzer.wiki

import android.content.Context

/**
 * Wiki articles the app links to directly (info buttons). [id] is the file name in
 * `assets/wiki` without `.md`; the content tests check that every topic has an article.
 */
enum class WikiTopic(val id: String) {
    // Basics
    DECIBELS("decibels"),
    FREQUENCY("frequency-and-octaves"),
    FFT("fft-and-windows"),
    SIGNAL_TO_NOISE("signal-to-noise"),
    IMPULSE_RESPONSE("impulse-response"),
    AUDIO_SETUP("audio-setup"),

    // Frequency response tool
    DATABASE("database"),
    RESULTS("results"),
    SWEEP("sweep"),
    DECONVOLUTION("deconvolution"),
    IR_WINDOW("ir-window"),
    FREQUENCY_RESPONSE("frequency-response"),
    HARMONIC_DISTORTION("harmonic-distortion"),
    RUB_AND_BUZZ("rub-and-buzz"),
    SMOOTHING("smoothing"),
    MEASUREMENT_QUALITY("measurement-quality"),
    MIC_CALIBRATION("mic-calibration"),
    NETWORK_OUTPUT("network-output"),
    POSITION_AVERAGE("position-average"),
    COMPARE("compare"),

    // EQ
    EQ_SUGGESTION("eq-suggestion"),
    EQ_TARGET("eq-target"),
    EQ_FILTERS("eq-filters"),

    // Live
    LIVE_SPECTRUM("live-spectrum"),
    MIC_PROCESSING("mic-processing"),
    BPM("bpm"),
    TAP_TEMPO("tap-tempo"),

    // Sound level
    SOUND_LEVEL("sound-level"),
    FREQUENCY_WEIGHTING("frequency-weighting"),
    DIN_15905("din-15905"),
    OCTAVE_BANDS("octave-bands"),

    // Tuning tools
    TIME_ALIGNMENT("time-alignment"),
    FEEDBACK("feedback"),
    STEPPED("stepped"),
    MULTITONE("multitone"),
    TRANSFER_FUNCTION("transfer-function"),

    // Room
    REVERBERATION("reverberation"),
    CLARITY("clarity"),
    ROOM_MODES("room-modes"),
    ROOM_MAP("room-map"),

    // About the app
    LICENCES("licences"),
    ;

    companion object {
        fun of(id: String): WikiTopic? = entries.firstOrNull { it.id == id }
    }
}

/** All wiki content, parsed once from the app's assets. */
class Wiki(val index: WikiIndex, private val articles: Map<String, WikiArticle>) {

    fun article(id: String): WikiArticle? = articles[id]

    fun article(topic: WikiTopic): WikiArticle? = articles[topic.id]

    val allArticles: Collection<WikiArticle> get() = articles.values

    /** Index entries whose title, summary or text contain every word of [query], best matches first. */
    fun search(query: String): List<WikiIndexEntry> {
        val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        return index.entries.mapNotNull { entry ->
            val head = (entry.title + " " + entry.summary).lowercase()
            val body = articles[entry.id]?.plainText?.lowercase() ?: ""
            if (words.all { it in head || it in body }) {
                val score = words.count { it in entry.title.lowercase() } * 4 + words.count { it in head } * 2 + 1
                entry to score
            } else {
                null
            }
        }.sortedByDescending { it.second }.map { it.first }
    }

    companion object {
        const val DIR = "wiki"
        const val INDEX = "index"

        @Volatile
        private var cached: Wiki? = null

        /** Loads and parses the articles (a few milliseconds); cached for the process. */
        fun get(context: Context): Wiki = cached ?: synchronized(this) {
            val assets = context.assets
            val names = assets.list(DIR)?.filter { it.endsWith(".md") }
            cached ?: load(names) { name -> assets.open("$DIR/$name").bufferedReader().use { it.readText() } }
                .also { cached = it }
        }

        /** Builds the wiki from files read by [read] (file name → content); [names] lists the article files. */
        fun load(names: List<String>? = null, read: (String) -> String): Wiki {
            val index = WikiMarkdown.parseIndex(read("$INDEX.md"))
            val ids = (names?.map { it.removeSuffix(".md") } ?: (index.entries.map { it.id } + WikiTopic.entries.map { it.id }))
                .filter { it != INDEX }
                .distinct()
            val articles = ids.mapNotNull { id ->
                runCatching { WikiMarkdown.parseArticle(id, read("$id.md")) }.getOrNull()?.let { id to it }
            }.toMap()
            return Wiki(index, articles)
        }
    }
}
