package com.szdict.core.domain

import com.szdict.core.api.DictError
import com.szdict.core.api.DictException
import com.szdict.core.api.Radical
import com.szdict.core.api.RadicalCharacter
import com.szdict.core.api.Reading
import com.szdict.core.api.RowRef
import com.szdict.core.api.Script
import com.szdict.core.store.Proj
import com.szdict.core.engine.Ranking
import com.szdict.core.engine.cpToString
import com.szdict.core.engine.cps
import com.szdict.core.store.DictionaryStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The 214 radicals with every character of the dictionary filed under them (RAD-001…), over the radical index of
 * `packs/decomposition.db`. Which characters there are is read once for a script; strokes only for the radical opened.
 */
internal class RadicalIndex(private val store: DictionaryStore, private val cards: CardBuilder, private val cantonese: Boolean) {
    private class Filed(val character: String, val other: String?, val proj: Proj)
    private class Catalogue(val script: Script, val radicals: List<Radical>, val filed: Map<Int, List<Filed>>, val forms: Map<Int, List<String>>, val characters: Map<Int, String>)

    private val missing get() = DictException(DictError.AssetMissing("packs/decomposition.db"))
    private val lock = Mutex()
    private var catalogue: Catalogue? = null

    private suspend fun catalogue(script: Script): Catalogue = lock.withLock {
        catalogue?.takeIf { it.script == script } ?: load(script).also { catalogue = it }
    }

    suspend fun radicals(script: Script): List<Radical> = catalogue(script).radicals

    /** The radicals [text]'s characters are filed under, in the order of the characters. */
    suspend fun of(text: String, script: Script): Map<String, List<Int>> {
        val all = catalogue(script)
        return text.cps().map(::cpToString).distinct().associateWith { c ->
            all.characters.filter { (number, filed) -> c in filed || c in all.forms[number].orEmpty() }.keys.sorted()
        }.filterValues { it.isNotEmpty() }
    }

    private suspend fun load(script: Script): Catalogue {
        val index = store.radicalIndex() ?: throw missing
        val singles = store.singleCharacters()
        val simplified = script == Script.SIMPLIFIED
        return withContext(Dispatchers.Default) {
            val own = singles.groupBy { if (simplified) it.first else it.second }
            val foreign = singles.groupBy { if (simplified) it.second else it.first }
            fun row(c: String): Filed? {
                own[c]?.minWith(compareBy(Ranking.primary) { it.third })?.let { (simp, trad, proj) -> return Filed(c, (if (simplified) trad else simp).takeIf { it != c }, proj) }
                return foreign[c]?.minWith(compareBy(Ranking.primary) { it.third })?.let { (simp, trad, proj) -> Filed(c, if (simplified) simp else trad, proj) }
            }
            val order = Ranking.projComparator(cantonese)
            val filed = index.characters.mapValues { (_, text) ->
                val rows = LinkedHashMap<String, Filed>()
                text.cps().map(::cpToString).distinct().forEach { c -> row(c)?.let { rows[c] = it } }
                // A form of the other script stands in the row of its own character, unless that row names another one.
                rows.values.filter { it.character in own || rows[it.other]?.other != it.character }.sortedWith { a, b -> order.compare(a.proj, b.proj) }
            }
            val bases = (1..RADICALS).associateWith { number -> index.forms[number].orEmpty().firstOrNull { it in Bases[number - 1] } ?: Bases[number - 1] }
            val rows = store.decompositions(index.forms.values.flatten() + bases.values).orEmpty()
            val heads = bases.mapValues { (_, c) -> row(c)?.proj?.id }
            val cardOf = cards.build(heads.values.filterNotNull().distinct().map { RowRef(it) }, script, merge = false, exactInside = false).associateBy { it.id }
            val radicals = bases.map { (number, base) ->
                val form = (if (simplified) SimplifiedForms[number] else null) ?: SideForms[number] ?: base
                val card = heads[number]?.let(cardOf::get)
                Radical(
                    number, form, (listOf(base) + Variants[number].orEmpty()).distinct().filter { it != form },
                    ShortForms[form] ?: rows[form]?.strokes ?: rows[base]?.strokes ?: 0, rows[base]?.name.orEmpty().substringBefore(" / "),   // 月 is "moon / meat": as a radical of its own it is the moon
                    card?.takeUnless { it.noReading }?.reading ?: Reading.EMPTY, card?.takeIf { it.canPlayPronunciation }?.audio, card?.id, filed[number]?.size ?: 0,
                )
            }
            Catalogue(script, radicals, filed, index.forms, index.characters)
        }
    }

    /** What is filed under [number], by the strokes beside the radical and the most used first among equals. */
    suspend fun characters(number: Int, script: Script): List<RadicalCharacter> {
        val all = catalogue(script)
        val filed = all.filed[number].orEmpty()
        val forms = all.forms[number].orEmpty()
        val rows = store.decompositions(filed.map { it.character } + forms) ?: throw missing
        val strokesOf = forms.associateWith { ShortForms[it] ?: rows[it]?.strokes }
        val base = strokesOf[Bases[number - 1]] ?: 0
        val later = SimplifiedForms[number]?.let(strokesOf::get)
        return filed.map { f ->
            val row = rows[f.character]
            val beside = if (f.character in strokesOf) 0 else row?.strokes?.let { total ->
                val held = row.ids + row.parts.joinToString("")
                // The form it is written with; where the radical lies deeper (赖 = 束 + 负), the one of its script.
                val radical = forms.firstNotNullOfOrNull { form -> strokesOf[form]?.takeIf { form in held } }
                    ?: later?.takeIf { f.other != null && f.other.isNotEmpty() && script == Script.SIMPLIFIED } ?: base
                (total - radical).coerceAtLeast(0)
            } ?: 0
            RadicalCharacter(f.character, f.other, beside, f.proj.id)
        }.sortedBy { it.strokes }   // stable: the most used stay first
    }

    companion object {
        const val RADICALS = 214

        /** The radicals as characters, by number. */
        private val Bases: List<String> = (
            "一丨丶丿乙亅二亠人儿入八冂冖冫几凵刀力勹匕匚匸十卜卩厂厶又口囗土士夂夊夕大女子宀寸小尢尸屮山巛工己巾干幺广廴廾弋弓彐彡彳心戈戶手支攴文斗斤方无日" +
                "曰月木欠止歹殳毋比毛氏气水火爪父爻爿片牙牛犬玄玉瓜瓦甘生用田疋疒癶白皮皿目矛矢石示禸禾穴立竹米糸缶网羊羽老而耒耳聿肉臣自至臼舌舛舟艮色艸虍虫血行" +
                "衣襾見角言谷豆豕豸貝赤走足身車辛辰辵邑酉釆里金長門阜隶隹雨靑非面革韋韭音頁風飛食首香馬骨高髟鬥鬯鬲鬼魚鳥鹵鹿麥麻黃黍黑黹黽鼎鼓鼠鼻齊齒龍龜龠"
            ).cps().map(::cpToString)

        /** The form beside or under other parts, in both scripts: the list shows it, and names the character after it. */
        private val SideForms = mapOf(
            9 to "亻", 18 to "刂", 61 to "忄", 64 to "扌", 85 to "氵", 86 to "灬", 87 to "爫", 93 to "牜", 94 to "犭", 96 to "王", 113 to "礻",
            118 to "⺮", 122 to "罒", 130 to "月", 140 to "艹", 145 to "衤", 157 to "⻊", 162 to "辶", 163 to "阝", 170 to "阝",
        )

        private val SimplifiedForms = mapOf(
            120 to "纟", 147 to "见", 149 to "讠", 154 to "贝", 159 to "车", 167 to "钅", 168 to "长", 169 to "门", 178 to "韦", 181 to "页", 182 to "风", 183 to "飞",
            184 to "饣", 187 to "马", 195 to "鱼", 196 to "鸟", 199 to "麦", 205 to "黾", 210 to "齐", 211 to "齿", 212 to "龙", 213 to "龟",
        )

        /** Further forms worth naming beside the radical. */
        private val Variants = mapOf(26 to listOf("㔾"), 42 to listOf("⺌"), 61 to listOf("⺗"), 64 to listOf("龵"), 85 to listOf("氺"), 125 to listOf("耂"), 58 to listOf("彑"))

        /** Written shorter than the character they are counted as elsewhere. */
        private val ShortForms = mapOf("艹" to 3, "⺾" to 3, "辶" to 3, "阝" to 2)
    }
}
