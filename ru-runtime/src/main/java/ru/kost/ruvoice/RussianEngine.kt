package ru.kost.ruvoice

import android.content.Context
import org.pytorch.*
import ru.kost.ruvoice.bin.StressBin
import ru.kost.ruvoice.text.*
import java.io.Closeable
import java.util.concurrent.CancellationException
import kotlin.math.exp

/** Embedded v5_6_ru, shared Kseniya/Eugene weights. No separate TTS player. */
class RussianEngine(private val context: Context) : StressModels, Closeable {
    private val modules = mutableMapOf<String, Module>()
    private fun module(name: String): Module = modules.getOrPut(name) {
        // Uncompressed APK assets avoid a second installed copy of the 85 MB voice.
        if (name.startsWith("ru56/")) {
            val expected = pack.getJSONObject("modules").getJSONObject(name.substringAfter('/'))
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            var size = 0L
            context.assets.open(name).use { input -> val bytes = ByteArray(65536); while (true) { val n = input.read(bytes); if (n < 0) break; digest.update(bytes,0,n); size += n } }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            check(size == expected.getLong("bytes") && hash == expected.getString("sha256")) { "Повреждён ru56-пак" }
        }
        LiteModuleLoader.loadModuleFromAsset(context.assets, name)
    }
    private val pack by lazy {
        org.json.JSONObject(context.assets.open("ru56/pack.json").bufferedReader().use { it.readText() }).also {
            require(it.getInt("format") == 3 && it.getString("runtime") == "torchscript-lite" && it.getString("id") == "ru56")
            for (voice in RussianVoice.entries) {
                require(it.getJSONObject("speakers").getLong(voice.key) == voice.speakerId)
            }
        }
    }
    private val data by lazy {
        val d = context.assets.openFd("silero/stress.bin").use { fd ->
            fd.createInputStream().channel.use { channel ->
                SileroData(StressBin.File(channel.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.length)))
            }
        }
        require(Symbols.fromJson(pack).symbolToId == d.symbolToId) { "Несовместимые символы ru56 и stress.bin" }
        Normalizer.morph = Morph.open(context)
        YoDict.shared = YoDict(d.yo)
        HardE.shared = HardE.open(context)
        Emoji.shared = Emoji.open(context)
        SymbolNames.cldr = SymbolNames.open(context)
        AssetTable.context = context.applicationContext
        LitePyTorchAndroid.setNumThreads(2)
        d
    }
    // TextPreparation already owns dictionary, language and Latin letter handling.
    // class_letter stays enabled so "класс С" / "категории В" use Silero letter names.
    private val rules = Rules().let { initial ->
        listOf("abbrev", "spell_cyr", "spell_lat", "letter_digit", "latin", "homoglyphs", "ssml", "focus")
            .fold(initial) { r, key -> r.with(key, false) }
    }
    fun synthesize(text: String, voice: RussianVoice = RussianVoice.KSENIYA, cancelled: () -> Boolean): FloatArray {
        fun checkCancelled() { if (cancelled()) throw CancellationException() }
        checkCancelled()
        val d = data
        val expanded = SingleRussianLetters.expand(text)
        val prepared = Layers.RU.prepare(expanded, d.allowed, rules)
        val stress = Stress(d, this, rules = rules)
        val (accented, _) = stress.modelEnd(stress.apply(prepared, text))
        val spoken = stress.clusterOnset(stress.stretchShort(accented))
        val seq = d.sequence(stress.forModel(spoken))
        // A punctuation-only RU fragment can normalize to no acoustic symbols.
        // The mel model indexes durations[-3], but SOS/EOS alone have length 2.
        // Keep the fragment/source mapping in the common queue as a short pause.
        if (seq.size == 2) {
            checkCancelled()
            return FloatArray(24000 * 120 / 1000)
        }
        val n = seq.size.toLong()
        val ones = FloatArray(seq.size) { 1f }
        val types = SentenceType.typeIds(prepared, SentenceType.classify(text, Layers.RU.questions(d), rules), seq.size, d)
        val args = arrayOf(
            IValue.from(Tensor.fromBlob(seq, longArrayOf(1, n))),
            IValue.from(Tensor.fromBlob(longArrayOf(voice.speakerId), longArrayOf(1))), IValue.from(24000L),
            IValue.optionalNull(), IValue.from(Tensor.fromBlob(ones, longArrayOf(1, n))),
            IValue.from(Tensor.fromBlob(ones, longArrayOf(1, n))), IValue.optionalNull(), IValue.optionalNull(),
            IValue.from("cpu"), IValue.from(-1L), IValue.from(false),
            IValue.from(Tensor.fromBlob(types, longArrayOf(1, n))), IValue.optionalNull())
        checkCancelled()
        val mel = module("ru56/tts_mel.ptl").forward(*args).toTuple()[0]
        checkCancelled()
        val hidden = module("ru56/backbone.ptl").forward(mel)
        checkCancelled()
        val result = module("ru56/head.ptl").forward(hidden, IValue.from(24000L), IValue.from(0.0), IValue.from(true)).toTensor().dataAsFloatArray
        checkCancelled()
        return result
    }
    override fun accentor(words: List<String>): Pair<Array<FloatArray>, Array<FloatArray>> {
        val out = module("silero/accentor.ptl").forward(IValue.listFrom(*words.map { IValue.from(it) }.toTypedArray())).toTuple()
        fun rows(t: Tensor): Array<FloatArray> {
            val cols = t.shape()[1].toInt(); val v = t.dataAsFloatArray
            return Array(t.shape()[0].toInt()) { row ->
                val a = FloatArray(cols) { v[row * cols + it] }; val max = a.max()
                val e = a.map { exp((it - max).toDouble()) }; val sum = e.sum()
                FloatArray(cols) { (e[it] / sum).toFloat() }
            }
        }
        return rows(out[0].toTensor()) to rows(out[1].toTensor())
    }
    override fun homo(ids: List<LongArray>, starts: LongArray, ends: LongArray): FloatArray {
        if (ids.isEmpty()) return FloatArray(0)
        val len = ids.maxOf { it.size }; val flat = LongArray(ids.size * len) { data.bertPad.toLong() }
        ids.forEachIndexed { i, row -> row.copyInto(flat, i * len) }
        val out = module("silero/homo.ptl").forward(
            IValue.from(Tensor.fromBlob(flat, longArrayOf(ids.size.toLong(), len.toLong()))),
            IValue.from(Tensor.fromBlob(starts, longArrayOf(ids.size.toLong()))),
            IValue.from(Tensor.fromBlob(ends, longArrayOf(ids.size.toLong())))).toTensor().dataAsFloatArray
        return FloatArray(ids.size) { (1.0 / (1.0 + exp(-out[it].toDouble()))).toFloat() }
    }
    /** Loads only the stress dictionary and BERT/accentor models (skips 85 MB ru56 TTS weights). */
    fun ensureStress() {
        data
        module("silero/accentor.ptl")
        module("silero/homo.ptl")
    }
    /** True when the word is resolved by context in Russian homograph dictionaries. */
    fun isHomograph(word: String): Boolean {
        val d = data
        val e = word.replace('ё', 'е')
        return listOf(word, e).any { it in d.homodict || it in d.gram || it in d.phrases }
    }
    /** Splits a paragraph into sentences and returns Stress output for each segment (with '+' before stressed vowels). */
    fun accentSegments(text: String, accentRules: Rules): List<String> {
        val d = data
        val stress = Stress(d, this, rules = accentRules, layer = Layers.RU)
        return Splitter.sentences(text, accentRules, layer = Layers.RU).map { seg ->
            val prepared = Layers.RU.prepare(seg, d.allowed, accentRules)
            stress.apply(prepared, seg)
        }
    }
    override fun close() { modules.values.forEach { it.destroy() }; modules.clear() }
}
