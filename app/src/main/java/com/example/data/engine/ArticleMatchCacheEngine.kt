package com.example.data.engine

import com.example.data.model.ArticleEntity
import com.example.data.model.VocabularyWordEntity
import com.example.data.pdf.ArticleContentBlock
import com.example.data.pdf.ArticleRichContentParser
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class WordPlaceFields(
    val place1: String,
    val place2: String,
    val place3: String
)

data class CachedTokenMatch(
    val place: Int,
    val wordIds: List<String>
)

data class ArticleListMeta(
    val cleanPreview: String,
    val websiteDisplay: String,
    val dateDisplay: String,
    val wordCount: Int
)

class VocabPlaceIndex(
    val signature: String,
    val wordById: Map<String, VocabularyWordEntity>,
    val place1MultiMap: Map<String, List<VocabularyWordEntity>>,
    val place2MultiMap: Map<String, List<VocabularyWordEntity>>,
    val place3MultiMap: Map<String, List<VocabularyWordEntity>>,
    val sortedPlace1Keys: List<String>,
    val sortedPlace2Keys: List<String>,
    val sortedPlace3Keys: List<String>
) {
    fun resolveWordIds(wordIds: List<String>): List<VocabularyWordEntity> {
        if (wordIds.isEmpty()) return emptyList()
        return wordIds.mapNotNull { wordById[it] }
    }
}

data class CachedArticleMatchData(
    val articleId: String,
    val contentHash: String,
    val vocabSignature: String,
    val matchMode: String,
    val minWordLength: String,
    val parsedBlocks: List<ArticleContentBlock>,
    val readableContent: String,
    val wordCount: Int,
    val matchedTokens: Map<String, CachedTokenMatch>
)

/**
 * Thread-safe, offline-persisted cache & precomputation engine for Read Article:
 * 1. Parses `customPlacesJson` once per vocabulary word instead of repeatedly on the UI thread.
 * 2. Caches `VocabPlaceIndex` across navigation & status-only word ratings (`know`/`dont_know`).
 * 3. Pre-computes and caches parsed article blocks + matched vocabulary tokens both in memory
 *    and offline on disk (`filesDir/article_match_cache/`) so already-loaded articles reopen
 *    immediately without re-parsing or re-scanning the entire vocabulary.
 */
object ArticleMatchCacheEngine {

    private val tokenRegex = Regex("""[\w\u0980-\u09FF]+""")
    private val splitPlaceRegex = Regex("""[,;/|।]+""")
    private val splitPlace1Regex = Regex("""[,;/]+""")
    private val whitespaceRegex = Regex("""\s+""")

    private const val MAX_VOCAB_INDEX_CACHE = 4
    private const val MAX_ARTICLE_MEM_CACHE = 24
    private const val MAX_LIST_META_CACHE = 400
    private const val MAX_DISK_CACHE_FILES = 120

    private val vocabIndexLock = Any()
    private val vocabIndexCache = object : LinkedHashMap<String, VocabPlaceIndex>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, VocabPlaceIndex>?): Boolean =
            size > MAX_VOCAB_INDEX_CACHE
    }

    private val articleMemLock = Any()
    private val articleMemCache = object : LinkedHashMap<String, CachedArticleMatchData>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedArticleMatchData>?): Boolean =
            size > MAX_ARTICLE_MEM_CACHE
    }

    private val parsedBlocksMemLock = Any()
    private val parsedBlocksMemCache = object : LinkedHashMap<String, Triple<List<ArticleContentBlock>, String, Int>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Triple<List<ArticleContentBlock>, String, Int>>?): Boolean =
            size > MAX_ARTICLE_MEM_CACHE
    }

    private val listMetaCache = ConcurrentHashMap<String, ArticleListMeta>()
    private val wordPlacesCache = ConcurrentHashMap<String, WordPlaceFields>()

    fun cacheDir(filesDir: File): File = File(filesDir, "article_match_cache")

    fun extractWordPlaces(w: VocabularyWordEntity): WordPlaceFields {
        val rawJson = w.customPlacesJson.orEmpty()
        val cacheKey = "${w.id}|${rawJson.hashCode()}|${w.word.hashCode()}|${w.meaning.hashCode()}|${w.synonyms.orEmpty().hashCode()}"
        wordPlacesCache[cacheKey]?.let { return it }

        var p1: String? = null
        var p2: String? = null
        var p3: String? = null

        if (rawJson.isNotBlank()) {
            try {
                val json = JSONObject(rawJson)
                val entries = mutableListOf<Pair<String, String>>()
                val keys = json.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = json.optString(k, "").trim()
                    if (v.isNotBlank()) entries.add(k to v)
                }

                // Place 1
                for ((k, v) in entries) {
                    val kClean = k.lowercase(Locale.ROOT).replace("_", "").replace(" ", "").replace("-", "")
                    if (kClean == "place1" || kClean.startsWith("place1") || kClean == "word") {
                        p1 = v
                        break
                    }
                }
                if (p1 == null && entries.isNotEmpty()) {
                    p1 = entries[0].second
                }

                // Place 2
                for ((k, v) in entries) {
                    val kClean = k.lowercase(Locale.ROOT).replace("_", "").replace(" ", "").replace("-", "")
                    if (kClean == "place2" || kClean.startsWith("place2") ||
                        kClean.contains("meaning") || kClean.contains("definition") || kClean.contains("translation")
                    ) {
                        p2 = v
                        break
                    }
                }
                if (p2 == null && entries.size >= 2) {
                    p2 = entries[1].second
                }

                // Place 3
                for ((k, v) in entries) {
                    val kClean = k.lowercase(Locale.ROOT).replace("_", "").replace(" ", "").replace("-", "")
                    if (kClean == "place3" || kClean.startsWith("place3")) {
                        p3 = v
                        break
                    }
                }
                if (p3 == null) {
                    for ((k, v) in entries) {
                        val kLower = k.lowercase(Locale.ROOT)
                        if (kLower.contains("synonym") || kLower.contains("example") || kLower.contains("sentence")) {
                            p3 = v
                            break
                        }
                    }
                }
                if (p3 == null && entries.size >= 3) {
                    p3 = entries[2].second
                }
            } catch (_: Exception) {
            }
        }

        val resolved = WordPlaceFields(
            place1 = (p1 ?: w.word).trim(),
            place2 = (p2 ?: w.meaning).trim(),
            place3 = (p3 ?: (w.synonyms?.ifBlank { null } ?: w.example?.ifBlank { null } ?: w.extraMeaning ?: "")).trim()
        )
        if (wordPlacesCache.size > 8000) {
            wordPlacesCache.clear()
        }
        wordPlacesCache[cacheKey] = resolved
        return resolved
    }

    /**
     * Computes a deterministic signature of the active vocabulary + course/blocked filters,
     * deliberately ignoring mutable `status` ratings so rating words in the popup never
     * invalidates the precomputed article matches.
     */
    fun computeVocabSignature(
        words: List<VocabularyWordEntity>,
        selectedCourseIds: Set<String>,
        blockedWordsSet: Set<String>
    ): String {
        val sb = StringBuilder(256)
        sb.append("c=").append(selectedCourseIds.sorted().joinToString(",")).append('|')
        sb.append("b=").append(blockedWordsSet.sorted().joinToString(",")).append('|')
        val relevant = if (selectedCourseIds.isEmpty()) {
            words
        } else {
            words.filter { it.courseId in selectedCourseIds }
        }
        var accHash = 17L
        for (w in relevant) {
            var h = w.id.hashCode().toLong()
            h = 31L * h + w.word.hashCode()
            h = 31L * h + w.meaning.hashCode()
            h = 31L * h + (w.synonyms?.hashCode() ?: 0)
            h = 31L * h + (w.example?.hashCode() ?: 0)
            h = 31L * h + (w.extraMeaning?.hashCode() ?: 0)
            h = 31L * h + (w.customPlacesJson?.hashCode() ?: 0)
            accHash = accHash xor (h * 0x100000001B3L)
            accHash = java.lang.Long.rotateLeft(accHash, 7)
        }
        sb.append("n=").append(relevant.size).append("|h=").append(java.lang.Long.toHexString(accHash))
        return sb.toString()
    }

    fun peekVocabIndex(
        words: List<VocabularyWordEntity>,
        selectedCourseIds: Set<String>,
        blockedWordsSet: Set<String>
    ): VocabPlaceIndex? {
        val sig = computeVocabSignature(words, selectedCourseIds, blockedWordsSet)
        synchronized(vocabIndexLock) {
            return vocabIndexCache[sig]
        }
    }

    fun getOrBuildVocabIndex(
        words: List<VocabularyWordEntity>,
        selectedCourseIds: Set<String>,
        blockedWordsSet: Set<String>
    ): VocabPlaceIndex {
        val sig = computeVocabSignature(words, selectedCourseIds, blockedWordsSet)
        synchronized(vocabIndexLock) {
            vocabIndexCache[sig]?.let { return it }
        }

        val courseFiltered = if (selectedCourseIds.isEmpty()) {
            words
        } else {
            words.filter { it.courseId in selectedCourseIds }
        }

        val wordById = LinkedHashMap<String, VocabularyWordEntity>(courseFiltered.size)
        val p1Map = HashMap<String, MutableList<VocabularyWordEntity>>(courseFiltered.size * 2)
        val p2Map = HashMap<String, MutableList<VocabularyWordEntity>>(courseFiltered.size * 2)
        val p3Map = HashMap<String, MutableList<VocabularyWordEntity>>(courseFiltered.size * 2)

        val p1Ids = HashMap<String, HashSet<String>>()
        val p2Ids = HashMap<String, HashSet<String>>()
        val p3Ids = HashMap<String, HashSet<String>>()

        fun addToMap(
            target: HashMap<String, MutableList<VocabularyWordEntity>>,
            seen: HashMap<String, HashSet<String>>,
            key: String,
            word: VocabularyWordEntity
        ) {
            if (key.isBlank()) return
            val idSet = seen.getOrPut(key) { HashSet(4) }
            if (idSet.add(word.id)) {
                target.getOrPut(key) { ArrayList(2) }.add(word)
            }
        }

        for (w in courseFiltered) {
            val places = extractWordPlaces(w)
            val w1 = w.word.trim().lowercase(Locale.ROOT)
            val p1Key = places.place1.lowercase(Locale.ROOT)
            val p2Key = places.place2.lowercase(Locale.ROOT)
            val p3Key = places.place3.lowercase(Locale.ROOT)

            if (w1 in blockedWordsSet || p1Key in blockedWordsSet || p2Key in blockedWordsSet || p3Key in blockedWordsSet) {
                continue
            }

            wordById[w.id] = w

            if (w1.isNotBlank()) addToMap(p1Map, p1Ids, w1, w)
            if (p1Key.isNotBlank()) {
                addToMap(p1Map, p1Ids, p1Key, w)
                val parts = p1Key.split(splitPlace1Regex)
                for (rawPart in parts) {
                    val part = rawPart.trim()
                    if (part.isNotBlank()) addToMap(p1Map, p1Ids, part, w)
                }
            }

            val rawMeaning = w.meaning.trim().lowercase(Locale.ROOT)
            if (rawMeaning.isNotBlank()) {
                addToMap(p2Map, p2Ids, rawMeaning, w)
                val parts = rawMeaning.split(splitPlaceRegex)
                for (rawPart in parts) {
                    val part = rawPart.trim()
                    if (part.isNotBlank()) addToMap(p2Map, p2Ids, part, w)
                }
            }
            if (p2Key.isNotBlank() && p2Key != rawMeaning) {
                addToMap(p2Map, p2Ids, p2Key, w)
                val parts = p2Key.split(splitPlaceRegex)
                for (rawPart in parts) {
                    val part = rawPart.trim()
                    if (part.isNotBlank()) addToMap(p2Map, p2Ids, part, w)
                }
            }

            if (p3Key.isNotBlank()) {
                addToMap(p3Map, p3Ids, p3Key, w)
                val parts = p3Key.split(splitPlaceRegex)
                for (rawPart in parts) {
                    val part = rawPart.trim()
                    if (part.isNotBlank()) addToMap(p3Map, p3Ids, part, w)
                }
            }
            val syn = w.synonyms?.trim()?.lowercase(Locale.ROOT).orEmpty()
            if (syn.isNotBlank() && syn != p3Key) {
                val synParts = syn.split(splitPlaceRegex)
                for (rawPart in synParts) {
                    val part = rawPart.trim()
                    if (part.isNotBlank()) addToMap(p3Map, p3Ids, part, w)
                }
            }
        }

        val sortedP1 = p1Map.keys.sortedByDescending { it.length }
        val sortedP2 = p2Map.keys.sortedByDescending { it.length }
        val sortedP3 = p3Map.keys.sortedByDescending { it.length }

        val index = VocabPlaceIndex(
            signature = sig,
            wordById = wordById,
            place1MultiMap = p1Map,
            place2MultiMap = p2Map,
            place3MultiMap = p3Map,
            sortedPlace1Keys = sortedP1,
            sortedPlace2Keys = sortedP2,
            sortedPlace3Keys = sortedP3
        )

        synchronized(vocabIndexLock) {
            vocabIndexCache[sig] = index
        }
        return index
    }

    fun getOrComputeListMeta(article: ArticleEntity): ArticleListMeta {
        val key = "${article.id}|${article.content.hashCode()}|${article.sourceUrl.hashCode()}|${article.publishedDate.hashCode()}|${article.websiteName.hashCode()}"
        listMetaCache[key]?.let { return it }

        val cachedBlocks = synchronized(parsedBlocksMemLock) {
            parsedBlocksMemCache[computeContentHash(article.content)]
        }
        val (preview, computedWordCount) = if (cachedBlocks != null) {
            cachedBlocks.second.take(140).replace('\n', ' ') to cachedBlocks.third
        } else {
            // Fast path for list cards: only parse a short prefix for preview so long articles never block frame 1
            val snippetRaw = if (article.content.length > 700) article.content.take(700) else article.content
            val snippetBlocks = ArticleRichContentParser.parseBlocks(snippetRaw)
            val snippetClean = toCleanReaderTextFromBlocks(snippetBlocks, snippetRaw)
            val wc = if (article.wordCount > 0) {
                article.wordCount
            } else {
                article.content.split(whitespaceRegex).count { it.isNotBlank() }
            }
            snippetClean.take(140).replace('\n', ' ') to wc
        }
        val meta = ArticleListMeta(
            cleanPreview = preview,
            websiteDisplay = ArticleRichContentParser.deriveWebsiteName(article),
            dateDisplay = ArticleRichContentParser.derivePublishedDate(article),
            wordCount = if (article.wordCount > 0) article.wordCount else computedWordCount
        )
        if (listMetaCache.size > MAX_LIST_META_CACHE) {
            listMetaCache.clear()
        }
        listMetaCache[key] = meta
        return meta
    }

    fun warmListMetas(articles: List<ArticleEntity>) {
        for (art in articles) {
            getOrComputeListMeta(art)
        }
    }

    fun computeContentHash(content: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(content.toByteArray(Charsets.UTF_8))
        return buildString(16) {
            for (i in 0 until 8) {
                append(String.format(Locale.US, "%02x", digest[i]))
            }
        } + "_" + content.length
    }

    fun minLengthInt(minWordLengthSetting: String): Int = when (minWordLengthSetting) {
        "3" -> 3
        "4" -> 4
        "5" -> 5
        "5+" -> 6
        else -> 3
    }

    private fun memCacheKey(
        articleId: String,
        contentHash: String,
        vocabSignature: String,
        matchMode: String,
        minWordLength: String
    ): String = "$articleId|$contentHash|$vocabSignature|$matchMode|$minWordLength"

    fun getCachedFromMemoryOnly(
        article: ArticleEntity,
        vocabSignature: String,
        matchMode: String,
        minWordLength: String
    ): CachedArticleMatchData? {
        val cHash = computeContentHash(article.content)
        val key = memCacheKey(article.id, cHash, vocabSignature, matchMode, minWordLength)
        synchronized(articleMemLock) {
            return articleMemCache[key]
        }
    }

    fun getOrComputeArticleMatchData(
        cacheRootDir: File?,
        article: ArticleEntity,
        vocabIndex: VocabPlaceIndex,
        matchMode: String,
        minWordLength: String
    ): CachedArticleMatchData {
        val contentHash = computeContentHash(article.content)
        val memKey = memCacheKey(article.id, contentHash, vocabIndex.signature, matchMode, minWordLength)

        synchronized(articleMemLock) {
            articleMemCache[memKey]?.let { return it }
        }

        // Check offline disk cache
        if (cacheRootDir != null) {
            val diskHit = readFromDisk(
                cacheRootDir = cacheRootDir,
                articleId = article.id,
                expectedContentHash = contentHash,
                expectedVocabSignature = vocabIndex.signature,
                expectedMatchMode = matchMode,
                expectedMinWordLength = minWordLength,
                vocabIndex = vocabIndex
            )
            if (diskHit != null) {
                synchronized(articleMemLock) {
                    articleMemCache[memKey] = diskHit
                }
                return diskHit
            }
        }

        val (parsedBlocks, readableContent, wordCount) = getOrParseBlocks(article.content)
        val matchedTokens = computeMatchedTokensForBlocks(
            blocks = parsedBlocks,
            fallbackText = readableContent,
            vocabIndex = vocabIndex,
            matchMode = matchMode,
            minWordLength = minWordLength
        )

        val computed = CachedArticleMatchData(
            articleId = article.id,
            contentHash = contentHash,
            vocabSignature = vocabIndex.signature,
            matchMode = matchMode,
            minWordLength = minWordLength,
            parsedBlocks = parsedBlocks,
            readableContent = readableContent,
            wordCount = wordCount,
            matchedTokens = matchedTokens
        )

        synchronized(articleMemLock) {
            articleMemCache[memKey] = computed
        }

        if (cacheRootDir != null) {
            writeToDiskSafe(cacheRootDir, computed)
        }
        return computed
    }

    fun evictArticleCache(cacheRootDir: File?, articleId: String) {
        synchronized(articleMemLock) {
            val iter = articleMemCache.entries.iterator()
            while (iter.hasNext()) {
                if (iter.next().value.articleId == articleId) {
                    iter.remove()
                }
            }
        }
        if (cacheRootDir != null) {
            runCatching {
                val file = diskFileForArticle(cacheRootDir, articleId)
                if (file.exists()) file.delete()
            }
        }
    }

    private fun getOrParseBlocks(rawContent: String): Triple<List<ArticleContentBlock>, String, Int> {
        val contentHash = computeContentHash(rawContent)
        synchronized(parsedBlocksMemLock) {
            parsedBlocksMemCache[contentHash]?.let { return it }
        }
        val blocks = ArticleRichContentParser.parseBlocks(rawContent)
        val cleanText = toCleanReaderTextFromBlocks(blocks, rawContent)
        val wordCount = cleanText.split(whitespaceRegex).count { it.isNotBlank() }
        val result = Triple(blocks, cleanText, wordCount)
        synchronized(parsedBlocksMemLock) {
            parsedBlocksMemCache[contentHash] = result
        }
        return result
    }

    fun toCleanReaderTextFromBlocks(blocks: List<ArticleContentBlock>, fallbackRaw: String): String {
        if (blocks.isEmpty()) return fallbackRaw
        return blocks.mapNotNull { block ->
            when (block) {
                is ArticleContentBlock.Heading -> cleanInlineMarkupFast(block.text)
                is ArticleContentBlock.BulletItem -> "${block.marker} ${cleanInlineMarkupFast(block.text)}"
                is ArticleContentBlock.Blockquote -> "“${cleanInlineMarkupFast(block.text)}”"
                is ArticleContentBlock.ImageBlock -> block.caption.takeIf { it.isNotBlank() }?.let { "[$it]" }
                is ArticleContentBlock.TableBlock -> {
                    val allRows = buildList {
                        if (block.headers.isNotEmpty()) add(block.headers)
                        addAll(block.rows)
                    }
                    allRows.joinToString("\n") { row ->
                        row.joinToString(" | ") { cleanInlineMarkupFast(it) }
                    }.takeIf { it.isNotBlank() }
                }
                is ArticleContentBlock.CodeBlock -> block.code
                is ArticleContentBlock.DividerBlock -> null
                is ArticleContentBlock.Paragraph -> cleanInlineMarkupFast(block.text)
            }
        }.joinToString("\n\n")
    }

    private fun cleanInlineMarkupFast(text: String): String {
        if (!text.contains('[') && !text.contains("http") && !text.contains('*') && !text.contains('_') && !text.contains('`') && !text.contains('~')) {
            return text
        }
        return ArticleRichContentParser.parseInlineSegments(text).joinToString("") { it.text }
    }

    private fun computeMatchedTokensForBlocks(
        blocks: List<ArticleContentBlock>,
        fallbackText: String,
        vocabIndex: VocabPlaceIndex,
        matchMode: String,
        minWordLength: String
    ): Map<String, CachedTokenMatch> {
        val minLen = minLengthInt(minWordLength)
        val eligibleP1 = if (matchMode == "partial") vocabIndex.sortedPlace1Keys.filter { it.length >= minLen } else emptyList()
        val eligibleP2 = if (matchMode == "partial") vocabIndex.sortedPlace2Keys.filter { it.length >= minLen } else emptyList()
        val eligibleP3 = if (matchMode == "partial") vocabIndex.sortedPlace3Keys.filter { it.length >= minLen } else emptyList()

        val matchedTokens = LinkedHashMap<String, CachedTokenMatch>()
        val evaluated = HashSet<String>()

        fun scanText(raw: String, parseInline: Boolean) {
            if (raw.isBlank()) return
            val segments = if (parseInline) {
                ArticleRichContentParser.parseInlineSegments(raw)
            } else {
                listOf(com.example.data.pdf.InlineRichSegment(raw, null))
            }
            for (seg in segments) {
                for (m in tokenRegex.findAll(seg.text)) {
                    val cleanToken = m.value.trim().lowercase(Locale.ROOT)
                    if (cleanToken.length < minLen || !evaluated.add(cleanToken)) continue

                    val match: CachedTokenMatch? = when {
                        vocabIndex.place1MultiMap.containsKey(cleanToken) ->
                            CachedTokenMatch(1, vocabIndex.place1MultiMap[cleanToken].orEmpty().map { it.id })
                        vocabIndex.place2MultiMap.containsKey(cleanToken) ->
                            CachedTokenMatch(2, vocabIndex.place2MultiMap[cleanToken].orEmpty().map { it.id })
                        vocabIndex.place3MultiMap.containsKey(cleanToken) ->
                            CachedTokenMatch(3, vocabIndex.place3MultiMap[cleanToken].orEmpty().map { it.id })
                        matchMode == "partial" -> {
                            val p1Key = eligibleP1.firstOrNull { k -> cleanToken.contains(k) || k.contains(cleanToken) }
                            if (p1Key != null) {
                                CachedTokenMatch(1, vocabIndex.place1MultiMap[p1Key].orEmpty().map { it.id })
                            } else {
                                val p2Key = eligibleP2.firstOrNull { k -> cleanToken.contains(k) || k.contains(cleanToken) }
                                if (p2Key != null) {
                                    CachedTokenMatch(2, vocabIndex.place2MultiMap[p2Key].orEmpty().map { it.id })
                                } else {
                                    val p3Key = eligibleP3.firstOrNull { k -> cleanToken.contains(k) || k.contains(cleanToken) }
                                    if (p3Key != null) {
                                        CachedTokenMatch(3, vocabIndex.place3MultiMap[p3Key].orEmpty().map { it.id })
                                    } else null
                                }
                            }
                        }
                        else -> null
                    }
                    if (match != null && match.wordIds.isNotEmpty()) {
                        matchedTokens[cleanToken] = match
                    }
                }
            }
        }

        if (blocks.isEmpty()) {
            scanText(fallbackText, parseInline = false)
        } else {
            for (block in blocks) {
                when (block) {
                    is ArticleContentBlock.Heading -> scanText(block.text, parseInline = true)
                    is ArticleContentBlock.BulletItem -> scanText(block.text, parseInline = true)
                    is ArticleContentBlock.Blockquote -> scanText(block.text, parseInline = true)
                    is ArticleContentBlock.Paragraph -> scanText(block.text, parseInline = true)
                    is ArticleContentBlock.TableBlock -> {
                        block.headers.forEach { scanText(it, parseInline = true) }
                        block.rows.forEach { row -> row.forEach { scanText(it, parseInline = true) } }
                    }
                    is ArticleContentBlock.ImageBlock,
                    is ArticleContentBlock.CodeBlock,
                    is ArticleContentBlock.DividerBlock -> Unit
                }
            }
        }
        return matchedTokens
    }

    private fun diskFileForArticle(cacheRootDir: File, articleId: String): File {
        val safeName = articleId.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "article" }
        val suffix = Integer.toHexString(articleId.hashCode())
        return File(cacheRootDir, "${safeName}_$suffix.json")
    }

    private fun writeToDiskSafe(cacheRootDir: File, data: CachedArticleMatchData) {
        runCatching {
            if (!cacheRootDir.exists()) {
                cacheRootDir.mkdirs()
            }
            val root = JSONObject().apply {
                put("version", 1)
                put("articleId", data.articleId)
                put("contentHash", data.contentHash)
                put("vocabSignature", data.vocabSignature)
                put("matchMode", data.matchMode)
                put("minWordLength", data.minWordLength)
                put("readableContent", data.readableContent)
                put("wordCount", data.wordCount)
                put("blocks", encodeBlocks(data.parsedBlocks))
                val matchesObj = JSONObject()
                for ((token, tm) in data.matchedTokens) {
                    val item = JSONObject().apply {
                        put("p", tm.place)
                        val arr = JSONArray()
                        tm.wordIds.forEach { arr.put(it) }
                        put("ids", arr)
                    }
                    matchesObj.put(token, item)
                }
                put("matches", matchesObj)
            }
            val target = diskFileForArticle(cacheRootDir, data.articleId)
            val tmp = File(cacheRootDir, target.name + ".tmp")
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (target.exists()) target.delete()
            tmp.renameTo(target)
            pruneDiskCacheIfNeeded(cacheRootDir)
        }
    }

    private fun readFromDisk(
        cacheRootDir: File,
        articleId: String,
        expectedContentHash: String,
        expectedVocabSignature: String,
        expectedMatchMode: String,
        expectedMinWordLength: String,
        vocabIndex: VocabPlaceIndex
    ): CachedArticleMatchData? {
        return runCatching {
            val file = diskFileForArticle(cacheRootDir, articleId)
            if (!file.isFile) return null
            val root = JSONObject(file.readText(Charsets.UTF_8))
            if (root.optInt("version", 0) != 1) return null
            if (root.optString("contentHash") != expectedContentHash) return null
            if (root.optString("vocabSignature") != expectedVocabSignature) return null
            if (root.optString("matchMode") != expectedMatchMode) return null
            if (root.optString("minWordLength") != expectedMinWordLength) return null

            val blocksArr = root.optJSONArray("blocks") ?: return null
            val blocks = decodeBlocks(blocksArr)
            val readableContent = root.optString("readableContent", "")
            val wordCount = root.optInt("wordCount", 0)

            val matchesObj = root.optJSONObject("matches") ?: JSONObject()
            val matchedTokens = LinkedHashMap<String, CachedTokenMatch>(matchesObj.length())
            val keys = matchesObj.keys()
            while (keys.hasNext()) {
                val tok = keys.next()
                val entry = matchesObj.optJSONObject(tok) ?: continue
                val place = entry.optInt("p", 1)
                val idsArr = entry.optJSONArray("ids") ?: continue
                val ids = ArrayList<String>(idsArr.length())
                for (i in 0 until idsArr.length()) {
                    val id = idsArr.optString(i, "")
                    if (id.isNotEmpty() && vocabIndex.wordById.containsKey(id)) {
                        ids.add(id)
                    }
                }
                if (ids.isNotEmpty()) {
                    matchedTokens[tok] = CachedTokenMatch(place, ids)
                }
            }

            // Touch mtime for LRU pruning
            file.setLastModified(System.currentTimeMillis())

            CachedArticleMatchData(
                articleId = articleId,
                contentHash = expectedContentHash,
                vocabSignature = expectedVocabSignature,
                matchMode = expectedMatchMode,
                minWordLength = expectedMinWordLength,
                parsedBlocks = blocks,
                readableContent = readableContent,
                wordCount = wordCount,
                matchedTokens = matchedTokens
            )
        }.getOrNull()
    }

    private fun pruneDiskCacheIfNeeded(cacheRootDir: File) {
        val files = cacheRootDir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: return
        if (files.size <= MAX_DISK_CACHE_FILES) return
        val sorted = files.sortedBy { it.lastModified() }
        val toRemove = files.size - MAX_DISK_CACHE_FILES
        for (i in 0 until toRemove) {
            runCatching { sorted[i].delete() }
        }
    }

    private fun encodeBlocks(blocks: List<ArticleContentBlock>): JSONArray {
        val arr = JSONArray()
        for (b in blocks) {
            val o = JSONObject()
            when (b) {
                is ArticleContentBlock.Heading -> {
                    o.put("t", "h")
                    o.put("l", b.level)
                    o.put("x", b.text)
                }
                is ArticleContentBlock.BulletItem -> {
                    o.put("t", "b")
                    o.put("m", b.marker)
                    o.put("x", b.text)
                    o.put("o", b.isOrdered)
                }
                is ArticleContentBlock.Blockquote -> {
                    o.put("t", "q")
                    o.put("x", b.text)
                }
                is ArticleContentBlock.ImageBlock -> {
                    o.put("t", "i")
                    o.put("c", b.caption)
                    o.put("u", b.url)
                }
                is ArticleContentBlock.TableBlock -> {
                    o.put("t", "tbl")
                    o.put("hh", b.hasHeaderRow)
                    o.put("h", JSONArray(b.headers))
                    val rowsArr = JSONArray()
                    b.rows.forEach { rowsArr.put(JSONArray(it)) }
                    o.put("r", rowsArr)
                }
                is ArticleContentBlock.CodeBlock -> {
                    o.put("t", "code")
                    o.put("lang", b.language)
                    o.put("x", b.code)
                }
                is ArticleContentBlock.DividerBlock -> {
                    o.put("t", "hr")
                }
                is ArticleContentBlock.Paragraph -> {
                    o.put("t", "p")
                    o.put("x", b.text)
                }
            }
            arr.put(o)
        }
        return arr
    }

    private fun decodeBlocks(arr: JSONArray): List<ArticleContentBlock> {
        val out = ArrayList<ArticleContentBlock>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            when (o.optString("t")) {
                "h" -> out.add(ArticleContentBlock.Heading(o.optInt("l", 2), o.optString("x")))
                "b" -> out.add(ArticleContentBlock.BulletItem(o.optString("m", "•"), o.optString("x"), o.optBoolean("o", false)))
                "q" -> out.add(ArticleContentBlock.Blockquote(o.optString("x")))
                "i" -> out.add(ArticleContentBlock.ImageBlock(o.optString("c"), o.optString("u")))
                "tbl" -> {
                    val hArr = o.optJSONArray("h") ?: JSONArray()
                    val headers = (0 until hArr.length()).map { hArr.optString(it) }
                    val rArr = o.optJSONArray("r") ?: JSONArray()
                    val rows = (0 until rArr.length()).map { rIdx ->
                        val row = rArr.optJSONArray(rIdx) ?: JSONArray()
                        (0 until row.length()).map { cIdx -> row.optString(cIdx) }
                    }
                    out.add(ArticleContentBlock.TableBlock(headers, rows, o.optBoolean("hh", true)))
                }
                "code" -> out.add(ArticleContentBlock.CodeBlock(o.optString("lang"), o.optString("x")))
                "hr" -> out.add(ArticleContentBlock.DividerBlock)
                "p" -> out.add(ArticleContentBlock.Paragraph(o.optString("x")))
            }
        }
        return out
    }
}
