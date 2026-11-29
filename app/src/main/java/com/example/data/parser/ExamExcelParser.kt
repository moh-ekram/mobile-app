package com.example.data.parser

import com.example.data.model.ExamCodec
import com.example.data.model.ExamCourseEntity
import com.example.data.model.ExamEntity
import com.example.data.model.ExamQuestionEntity
import java.io.ByteArrayInputStream
import java.util.Locale
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject

data class ParsedExamBundle(
    val exam: ExamEntity,
    val questions: List<ExamQuestionEntity>
)

data class ExamExcelImportResult(
    val courses: List<ExamCourseEntity> = emptyList(),
    val exams: List<ParsedExamBundle>,
    val totalQuestions: Int,
    val skippedRows: Int,
    val warnings: List<String> = emptyList()
)

/**
 * Parses Excel (.xlsx) and CSV (.csv) workbooks into Exam Courses, Ordered Serial Exams,
 * Routines/Schedules, and Questions.
 *
 * Standard 3-Tier Exam Workbook Schema:
 * 1) Sheet 1 (Courses):
 *    `CourseId | CourseTitle | Description`
 * 2) Sheet 2 (Exam Schedule / Meta):
 *    `CourseID | ExamTitle | Subject | RunningDate | Duration | MarksPerQuestion | NegativeMark | Syllabus | SheetName`
 * 3) Sheet 3+ (Question Sheets matching `SheetName`):
 *    `Id | Question | Opt1 | Opt2 | Opt3 | Opt4 | Opt5 | Ans | Explanation | Stem`
 *    (`Id` uniquely identifies each question for progress tracking & backup; `Opt5` is optional.)
 *
 * Also remains backward-compatible with legacy multi-column or single-sheet CSV exam layouts.
 */
object ExamExcelParser {

    private val courseSheetNames = setOf(
        "courses", "examcourses", "exam_courses", "batches", "course", "courselist"
    )

    private val indexSheetNames = setOf(
        "exams", "exam", "examlist", "exam_list", "exam list",
        "routine", "examroutine", "exam_routine",
        "schedule", "examschedule", "exam_schedule", "meta", "index", "summary"
    )

    private data class ExamMetaRow(
        val key: String,
        val examId: String,
        val title: String,
        val subject: String,
        val courseId: String,
        val courseTitle: String,
        val serialNumber: Int,
        val sheetName: String,
        val durationMinutes: Int,
        val totalMarksOverride: Double?,
        val passMarksOverride: Double?,
        val passPercentOverride: Double?,
        val marksPerQuestion: Double,
        val negativeMarkPerWrong: Double,
        val examDate: String,
        val startTime: String,
        val endTime: String,
        val syllabus: String,
        val description: String,
        val status: String
    )

    private data class RawQuestionRow(
        val examRef: String,
        val courseRef: String,
        val serialHint: Int?,
        val statusHint: String,
        val dateHint: String,
        val syllabusHint: String,
        val rowOrder: Int,
        val rowId: String,
        val question: String,
        val opt1: String,
        val opt2: String,
        val opt3: String,
        val opt4: String,
        val opt5: String,
        val answer: String,
        val explanation: String?,
        val stem: String?,
        val subject: String,
        val marksOverride: Double?
    )

    fun parseFromBytes(bytes: ByteArray, fileName: String): ExamExcelImportResult {
        val cleanFileName = fileName.trim().ifBlank { "Imported_Exams.xlsx" }
        val baseFileTitle = cleanFileName
            .substringBeforeLast('.')
            .replace('_', ' ')
            .trim()
            .ifBlank { "Imported Exam" }

        val isZipXlsx = bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte()

        val sheets: List<ParsedSheetData> = if (isZipXlsx || cleanFileName.endsWith(".xlsx", ignoreCase = true)) {
            XlsxWorkbookReader.parseMultiSheetXlsx(ByteArrayInputStream(bytes))
        } else {
            val text = bytes.toString(Charsets.UTF_8)
            val rows = XlsxWorkbookReader.parseCsvTabularRows(text)
            if (rows.isEmpty()) emptyList() else listOf(ParsedSheetData(baseFileTitle, rows))
        }

        if (sheets.isEmpty()) {
            throw WorkbookReadException("No readable sheets or rows were found in \"$cleanFileName\".")
        }

        return parseSheets(sheets, cleanFileName, baseFileTitle)
    }

    fun parseFromJson(
        jsonStr: String,
        fallbackCourseId: String = "",
        fallbackCourseTitle: String = "",
        fallbackSubtitle: String = "",
        fallbackDescription: String = "",
        fallbackSourceUrl: String = "",
        fallbackFileName: String = "catalog_exams.json"
    ): ExamExcelImportResult {
        val trimmed = jsonStr.trim()
        if (trimmed.isEmpty()) {
            throw WorkbookReadException("Exam JSON payload is empty.")
        }

        // Case 1: Array of sheets exported as [{name/sheetName, rows: [[...]]}] or root {sheets: [...]}
        if (trimmed.startsWith("{")) {
            val root = JSONObject(trimmed)
            val sheetsArr = root.optJSONArray("sheets")
            if (sheetsArr != null && sheetsArr.length() > 0) {
                val sheets = mutableListOf<ParsedSheetData>()
                for (i in 0 until sheetsArr.length()) {
                    val sObj = sheetsArr.optJSONObject(i) ?: continue
                    val sName = sObj.optString("sheetName", sObj.optString("name", "Sheet${i + 1}"))
                    val rowsArr = sObj.optJSONArray("rows") ?: continue
                    val tRows = mutableListOf<TabularRow>()
                    for (r in 0 until rowsArr.length()) {
                        val rowArr = rowsArr.optJSONArray(r) ?: continue
                        val cells = (0 until rowArr.length()).map { c -> rowArr.optString(c, "") }
                        tRows.add(TabularRow(r + 1, cells))
                    }
                    if (tRows.isNotEmpty()) {
                        sheets.add(ParsedSheetData(sName, tRows))
                    }
                }
                if (sheets.isNotEmpty()) {
                    val baseTitle = fallbackCourseTitle.ifBlank {
                        fallbackFileName.substringBeforeLast('.').replace('_', ' ').trim().ifBlank { "Exams" }
                    }
                    return parseSheets(sheets, fallbackFileName, baseTitle)
                }
            }
        }

        val now = System.currentTimeMillis()
        val coursesMap = linkedMapOf<String, ExamCourseEntity>()
        val rootObj = if (trimmed.startsWith("{")) JSONObject(trimmed) else null

        // Parse explicit courses / course if supplied
        val coursesArr = rootObj?.optJSONArray("courses")
        if (coursesArr != null) {
            for (i in 0 until coursesArr.length()) {
                val cObj = coursesArr.optJSONObject(i) ?: continue
                val title = cObj.optString("courseTitle", cObj.optString("title", cObj.optString("name", ""))).trim()
                if (title.isBlank()) continue
                val rawCid = ImportNormalization.normalizeId(
                    cObj.optString("courseId", cObj.optString("id", fallbackCourseId))
                )
                val cid = if (rawCid.isNotBlank()) toExamCourseId(rawCid) else toExamCourseId(title)
                coursesMap[cid] = ExamCourseEntity(
                    id = cid,
                    title = title,
                    subtitle = cObj.optString("subtitle", fallbackSubtitle).trim(),
                    description = cObj.optString("description", fallbackDescription).trim(),
                    isEnrolled = cObj.optBoolean("isEnrolled", false),
                    sourceUrl = fallbackSourceUrl,
                    sourceFileName = fallbackFileName,
                    createdAt = now,
                    updatedAt = now
                )
            }
        } else if (rootObj?.optJSONObject("course") != null) {
            val cObj = rootObj.getJSONObject("course")
            val title = cObj.optString("courseTitle", cObj.optString("title", fallbackCourseTitle)).trim()
            if (title.isNotBlank()) {
                val rawCid = ImportNormalization.normalizeId(
                    cObj.optString("courseId", cObj.optString("id", fallbackCourseId))
                )
                val cid = if (rawCid.isNotBlank()) toExamCourseId(rawCid) else toExamCourseId(title)
                coursesMap[cid] = ExamCourseEntity(
                    id = cid,
                    title = title,
                    subtitle = cObj.optString("subtitle", fallbackSubtitle).trim(),
                    description = cObj.optString("description", fallbackDescription).trim(),
                    isEnrolled = cObj.optBoolean("isEnrolled", false),
                    sourceUrl = fallbackSourceUrl,
                    sourceFileName = fallbackFileName,
                    createdAt = now,
                    updatedAt = now
                )
            }
        }

        val defaultCid = coursesMap.keys.firstOrNull()
            ?: fallbackCourseId.takeIf { it.isNotBlank() }?.let { toExamCourseId(it) }
            ?: toExamCourseId(fallbackCourseTitle.ifBlank { "general_exams" })
        val defaultCTitle = coursesMap[defaultCid]?.title
            ?: fallbackCourseTitle.ifBlank { "General Exams" }
        if (!coursesMap.containsKey(defaultCid) && defaultCTitle.isNotBlank()) {
            coursesMap[defaultCid] = ExamCourseEntity(
                id = defaultCid,
                title = defaultCTitle,
                subtitle = fallbackSubtitle,
                description = fallbackDescription,
                isEnrolled = false,
                sourceUrl = fallbackSourceUrl,
                sourceFileName = fallbackFileName,
                createdAt = now,
                updatedAt = now
            )
        }

        val examsArr: JSONArray = when {
            trimmed.startsWith("[") -> JSONArray(trimmed)
            rootObj != null -> rootObj.optJSONArray("exams")
                ?: rootObj.optJSONArray("examList")
                ?: rootObj.optJSONArray("items")
                ?: JSONArray()
            else -> JSONArray()
        }

        val bundles = mutableListOf<ParsedExamBundle>()
        var totalQuestions = 0
        var skippedRows = 0
        val warnings = mutableListOf<String>()

        for (i in 0 until examsArr.length()) {
            val eObj = examsArr.optJSONObject(i) ?: continue
            val eTitle = eObj.optString("examTitle", eObj.optString("title", eObj.optString("name", ""))).trim()
            if (eTitle.isBlank()) continue

            val rawCourseId = ImportNormalization.normalizeId(eObj.optString("courseId", eObj.optString("courseID", "")))
            val normalizedExamCourseId = if (rawCourseId.isNotBlank()) toExamCourseId(rawCourseId) else ""
            val matchedCourse = when {
                rawCourseId.isNotBlank() && coursesMap.containsKey(rawCourseId) -> coursesMap[rawCourseId]
                normalizedExamCourseId.isNotBlank() && coursesMap.containsKey(normalizedExamCourseId) -> coursesMap[normalizedExamCourseId]
                else -> coursesMap[defaultCid]
            }
            val finalCid = matchedCourse?.id ?: defaultCid
            val finalCTitle = matchedCourse?.title ?: defaultCTitle

            val rawExamId = ImportNormalization.normalizeId(eObj.optString("examId", eObj.optString("id", "")))
            val courseSlug = slugId(finalCid.removePrefix("exam_course_"))
            val key = if (rawExamId.isNotBlank()) slugId(rawExamId) else "${courseSlug}_${slugId(eTitle)}"
            val examId = if (rawExamId.startsWith("exam_")) rawExamId else "exam_$key"

            val subject = eObj.optString("subject", "General").trim().ifBlank { "General" }
            val marksPerQ = (eObj.optDouble("marksPerQuestion", 1.0)).takeIf { !it.isNaN() && it > 0.0 } ?: 1.0
            val negMark = (eObj.optDouble("negativeMark", eObj.optDouble("negativeMarkPerWrong", 0.0)))
                .takeIf { !it.isNaN() && it >= 0.0 } ?: 0.0
            val duration = eObj.optInt("durationMinutes", eObj.optInt("duration", 30)).coerceIn(1, 600)
            val examDate = eObj.optString("runningDate", eObj.optString("examDate", "")).trim()
            val syllabus = eObj.optString("syllabus", "").trim()
            val description = eObj.optString("description", "").trim()
            val startTime = eObj.optString("startTime", "").trim()
            val endTime = eObj.optString("endTime", "").trim()
            val serial = eObj.optInt("serialNumber", eObj.optInt("serial", i + 1)).coerceAtLeast(1)

            val qArr = eObj.optJSONArray("questions") ?: JSONArray()
            val seenQIds = hashSetOf<String>()
            val qEntities = mutableListOf<ExamQuestionEntity>()
            for (qIdx in 0 until qArr.length()) {
                val qObj = qArr.optJSONObject(qIdx) ?: continue
                val qText = ImportNormalization.cleanInvisibleChars(
                    qObj.optString("question", qObj.optString("Question", qObj.optString("prompt", "")))
                ).trim()
                if (qText.isBlank()) {
                    skippedRows++
                    continue
                }
                val opt1 = ImportNormalization.cleanInvisibleChars(qObj.optString("opt1", qObj.optString("Opt1", qObj.optString("option1", "")))).trim()
                val opt2 = ImportNormalization.cleanInvisibleChars(qObj.optString("opt2", qObj.optString("Opt2", qObj.optString("option2", "")))).trim()
                val opt3 = ImportNormalization.cleanInvisibleChars(qObj.optString("opt3", qObj.optString("Opt3", qObj.optString("option3", "")))).trim()
                val opt4 = ImportNormalization.cleanInvisibleChars(qObj.optString("opt4", qObj.optString("Opt4", qObj.optString("option4", "")))).trim()
                val opt5 = ImportNormalization.cleanInvisibleChars(qObj.optString("opt5", qObj.optString("Opt5", qObj.optString("option5", "")))).trim()
                val rawAns = qObj.optString("answer", qObj.optString("ans", qObj.optString("Ans", ""))).trim()
                val resolvedAns = resolveExamAnswer(listOf(opt1, opt2, opt3, opt4, opt5), rawAns)
                if (resolvedAns == null) {
                    skippedRows++
                    continue
                }
                val rawQId = ImportNormalization.normalizeId(qObj.optString("id", qObj.optString("Id", (qIdx + 1).toString())))
                val baseQId = "${examId}_q_${slugId(rawQId.ifBlank { (qIdx + 1).toString() })}"
                val finalQId = if (seenQIds.add(baseQId)) baseQId else "${baseQId}_r${qIdx + 1}".also { seenQIds.add(it) }
                val qMarks = qObj.optDouble("marks", marksPerQ).takeIf { !it.isNaN() && it > 0.0 } ?: marksPerQ
                qEntities.add(
                    ExamQuestionEntity(
                        id = finalQId,
                        examId = examId,
                        orderIndex = qEntities.size,
                        question = qText,
                        opt1 = opt1,
                        opt2 = opt2,
                        opt3 = opt3,
                        opt4 = opt4,
                        opt5 = opt5,
                        answer = resolvedAns,
                        explanation = ImportNormalization.cleanInvisibleChars(
                            qObj.optString("explanation", qObj.optString("Explanation", ""))
                        ).trim().ifBlank { null },
                        stem = ImportNormalization.cleanInvisibleChars(
                            qObj.optString("stem", qObj.optString("Stem", ""))
                        ).trim().ifBlank { null },
                        subject = qObj.optString("subject", subject).trim().ifBlank { subject },
                        marks = qMarks
                    )
                )
            }

            val totalMarks = if (qEntities.isNotEmpty()) qEntities.sumOf { it.marks } else 0.0
            val passMarks = if (totalMarks > 0.0) ((totalMarks * 0.40) * 100.0).roundToInt() / 100.0 else 0.0
            val resolvedStatus = normalizeExamStatus(eObj.optString("status", ""), qEntities.isNotEmpty())

            bundles.add(
                ParsedExamBundle(
                    exam = ExamEntity(
                        id = examId,
                        title = eTitle,
                        subject = subject,
                        description = description,
                        examDate = examDate,
                        durationMinutes = duration,
                        totalMarks = totalMarks,
                        passMarks = passMarks,
                        marksPerQuestion = marksPerQ.coerceAtLeast(0.25),
                        negativeMarkPerWrong = negMark,
                        status = resolvedStatus,
                        sourceFileName = fallbackFileName,
                        questionCount = qEntities.size,
                        createdAt = now,
                        updatedAt = now,
                        courseId = finalCid,
                        courseTitle = finalCTitle,
                        serialNumber = serial,
                        syllabus = syllabus,
                        startTime = startTime,
                        endTime = endTime
                    ),
                    questions = qEntities
                )
            )
            totalQuestions += qEntities.size
        }

        if (bundles.isEmpty() && coursesMap.isEmpty()) {
            throw WorkbookReadException("No valid exams found in JSON payload.")
        }

        return ExamExcelImportResult(
            courses = coursesMap.values.toList(),
            exams = bundles,
            totalQuestions = totalQuestions,
            skippedRows = skippedRows,
            warnings = warnings.take(10)
        )
    }

    private fun parseSheets(
        sheets: List<ParsedSheetData>,
        fileName: String,
        baseFileTitle: String
    ): ExamExcelImportResult {
        val coursesById = linkedMapOf<String, ExamCourseEntity>()
        val coursesByTitleNorm = linkedMapOf<String, ExamCourseEntity>()
        val metaByKey = linkedMapOf<String, ExamMetaRow>()
        val metaBySheetNorm = linkedMapOf<String, ExamMetaRow>()
        val metaByTitleNorm = linkedMapOf<String, ExamMetaRow>()
        val questionsByExamKey = linkedMapOf<String, MutableList<RawQuestionRow>>()
        val warnings = mutableListOf<String>()
        var skippedRows = 0

        val defaultCourseTitle = if (isGenericWorkbookTitle(baseFileTitle)) "General Exams" else baseFileTitle
        val rawCourseSheets = mutableListOf<Pair<ParsedSheetData, Int>>()
        val rawIndexSheets = mutableListOf<Pair<ParsedSheetData, Int>>()
        val questionSheets = mutableListOf<ParsedSheetData>()
        var nextAutoSerial = 1

        // Pass 1A: Classify all visible sheets first (Courses vs Exam Index/Schedule vs Question sheets)
        for (sheet in sheets) {
            val nonEmptyRows = sheet.rows.filter { row -> row.cells.any { it.isNotBlank() } }
            if (nonEmptyRows.isEmpty()) continue

            val questionHeaderIdx = findQuestionHeaderRowIndex(nonEmptyRows)
            val metaHeaderIdx = findExamMetaHeaderRowIndex(nonEmptyRows)
            val courseHeaderIdx = findCourseHeaderRowIndex(nonEmptyRows)
            val sheetNameNorm = normalizeKey(sheet.sheetName)

            val isCourseSheet = when {
                questionHeaderIdx < 0 && sheetNameNorm in courseSheetNames && courseHeaderIdx >= 0 -> true
                questionHeaderIdx < 0 && metaHeaderIdx < 0 && courseHeaderIdx >= 0 -> true
                else -> false
            }

            val isIndexSheet = when {
                isCourseSheet -> false
                questionHeaderIdx < 0 && metaHeaderIdx >= 0 -> true
                sheetNameNorm in indexSheetNames && metaHeaderIdx >= 0 && questionHeaderIdx < 0 -> true
                else -> false
            }

            when {
                isCourseSheet -> rawCourseSheets.add(ParsedSheetData(sheet.sheetName, nonEmptyRows) to courseHeaderIdx)
                isIndexSheet -> rawIndexSheets.add(ParsedSheetData(sheet.sheetName, nonEmptyRows) to metaHeaderIdx)
                questionHeaderIdx >= 0 -> questionSheets.add(ParsedSheetData(sheet.sheetName, nonEmptyRows))
                else -> warnings.add("Sheet \"${sheet.sheetName}\" skipped (no Question, Routine, or Course header found).")
            }
        }

        // Pass 1B: Parse Courses sheets before Exam Schedule sheets regardless of tab order
        for ((courseSheet, courseHeaderIdx) in rawCourseSheets) {
            val parsedCourses = parseCoursesSheet(courseSheet.rows, courseHeaderIdx, fileName)
            for (c in parsedCourses) {
                coursesById[c.id] = c
                coursesByTitleNorm[normalizeKey(c.title)] = c
            }
        }

        // Pass 1C: Parse Exam Schedule / Meta sheets
        for ((indexSheet, metaHeaderIdx) in rawIndexSheets) {
            val parsedMetas = parseExamMetaSheet(
                rows = indexSheet.rows,
                headerIdx = metaHeaderIdx,
                defaultCourseTitle = defaultCourseTitle,
                coursesById = coursesById,
                coursesByTitleNorm = coursesByTitleNorm
            )
            for (meta in parsedMetas) {
                metaByKey[meta.key] = meta
                metaByTitleNorm.putIfAbsent(normalizeKey(meta.title), meta)
                if (meta.sheetName.isNotBlank()) {
                    metaBySheetNorm[normalizeKey(meta.sheetName)] = meta
                }
                if (meta.serialNumber >= nextAutoSerial) {
                    nextAutoSerial = meta.serialNumber + 1
                }
            }
        }

        // Pass 2: Parse every Question sheet
        for (sheet in questionSheets) {
            val headerIdx = findQuestionHeaderRowIndex(sheet.rows)
            if (headerIdx < 0) continue

            val defaultSheetTitle = if (sheets.size == 1 && isGenericSheetName(sheet.sheetName)) {
                baseFileTitle
            } else {
                sheet.sheetName.trim().ifBlank { baseFileTitle }
            }

            val parsed = parseQuestionSheet(
                sheet = sheet,
                headerIdx = headerIdx,
                defaultExamTitle = defaultSheetTitle,
                defaultCourseTitle = defaultCourseTitle
            )
            skippedRows += parsed.skippedCount
            warnings.addAll(parsed.warnings)

            for (q in parsed.questions) {
                val matchedMeta = resolveMetaForQuestion(
                    examRef = q.examRef,
                    hasExplicitExamCol = parsed.hasExplicitExamCol,
                    sheetName = sheet.sheetName,
                    metaByKey = metaByKey,
                    metaByTitleNorm = metaByTitleNorm,
                    metaBySheetNorm = metaBySheetNorm
                )
                val targetKey = matchedMeta?.key ?: slugId(q.examRef.ifBlank { defaultSheetTitle })
                if (!metaByKey.containsKey(targetKey)) {
                    val title = q.examRef.ifBlank { defaultSheetTitle }
                    val courseTitle = q.courseRef.ifBlank { defaultCourseTitle }
                    val resolvedCourseId = coursesByTitleNorm[normalizeKey(courseTitle)]?.id
                        ?: "exam_course_${slugId(courseTitle)}"

                    val autoMeta = ExamMetaRow(
                        key = targetKey,
                        examId = "exam_$targetKey",
                        title = title,
                        subject = q.subject.ifBlank { "General" },
                        courseId = resolvedCourseId,
                        courseTitle = courseTitle,
                        serialNumber = q.serialHint ?: nextAutoSerial++,
                        sheetName = sheet.sheetName,
                        durationMinutes = 30,
                        totalMarksOverride = null,
                        passMarksOverride = null,
                        passPercentOverride = null,
                        marksPerQuestion = q.marksOverride ?: 1.0,
                        negativeMarkPerWrong = 0.0,
                        examDate = q.dateHint,
                        startTime = "",
                        endTime = "",
                        syllabus = q.syllabusHint,
                        description = "",
                        status = q.statusHint
                    )
                    metaByKey[targetKey] = autoMeta
                    metaByTitleNorm.putIfAbsent(normalizeKey(title), autoMeta)
                }
                questionsByExamKey.getOrPut(targetKey) { mutableListOf() }.add(q)
            }
        }

        // Pass 3: Build final ExamCourseEntity list + ExamEntity + ExamQuestionEntity bundles
        val now = System.currentTimeMillis()
        val bundles = mutableListOf<ParsedExamBundle>()
        var totalQuestionsCount = 0

        for ((key, meta) in metaByKey) {
            val rawQuestions = questionsByExamKey[key].orEmpty()
            val examId = meta.examId.ifBlank { "exam_$key" }

            val matchedCourse = coursesById[meta.courseId]
                ?: coursesByTitleNorm[normalizeKey(meta.courseTitle)]
            val finalCourseTitle = matchedCourse?.title ?: meta.courseTitle.ifBlank { defaultCourseTitle }
            val finalCourseId = matchedCourse?.id ?: meta.courseId.ifBlank { "exam_course_${slugId(finalCourseTitle)}" }

            if (!coursesById.containsKey(finalCourseId)) {
                val derivedCourse = ExamCourseEntity(
                    id = finalCourseId,
                    title = finalCourseTitle,
                    subtitle = "",
                    description = "Exam course series imported from $fileName",
                    isEnrolled = true,
                    sourceUrl = "",
                    sourceFileName = fileName,
                    createdAt = now,
                    updatedAt = now
                )
                coursesById[finalCourseId] = derivedCourse
                coursesByTitleNorm[normalizeKey(finalCourseTitle)] = derivedCourse
            }

            val seenQuestionIds = hashSetOf<String>()
            val questionEntities = rawQuestions.mapIndexed { idx, rq ->
                val qMarks = rq.marksOverride ?: meta.marksPerQuestion
                val rawRowId = rq.rowId.ifBlank { (idx + 1).toString() }
                val baseQId = "${examId}_q_${slugId(rawRowId)}"
                val qId = if (seenQuestionIds.add(baseQId)) {
                    baseQId
                } else {
                    if (warnings.size < 10) {
                        warnings.add("Exam \"${meta.title}\": duplicate question Id '$rawRowId' at row ${idx + 1}; disambiguated.")
                    }
                    "${baseQId}_r${idx + 1}".also { seenQuestionIds.add(it) }
                }
                ExamQuestionEntity(
                    id = qId,
                    examId = examId,
                    orderIndex = idx,
                    question = rq.question,
                    opt1 = rq.opt1,
                    opt2 = rq.opt2,
                    opt3 = rq.opt3,
                    opt4 = rq.opt4,
                    opt5 = rq.opt5,
                    answer = rq.answer,
                    explanation = rq.explanation,
                    stem = rq.stem,
                    subject = rq.subject.ifBlank { meta.subject },
                    marks = qMarks
                )
            }

            val computedTotalMarks = when {
                meta.totalMarksOverride != null && meta.totalMarksOverride > 0.0 -> meta.totalMarksOverride
                questionEntities.isNotEmpty() -> questionEntities.sumOf { it.marks }
                else -> 0.0
            }

            val computedPassMarks = when {
                meta.passMarksOverride != null && meta.passMarksOverride > 0.0 -> meta.passMarksOverride
                meta.passPercentOverride != null && computedTotalMarks > 0.0 ->
                    ((computedTotalMarks * meta.passPercentOverride) / 100.0 * 100.0).roundToInt() / 100.0
                computedTotalMarks > 0.0 -> ((computedTotalMarks * 0.40) * 100.0).roundToInt() / 100.0
                else -> 0.0
            }

            val inferredSubject = if (meta.subject.isBlank() || meta.subject == "General") {
                questionEntities.mapNotNull { it.subject.takeIf { s -> s.isNotBlank() && s != "General" } }
                    .groupingBy { it }
                    .eachCount()
                    .maxByOrNull { it.value }
                    ?.key
                    ?: "General"
            } else {
                meta.subject
            }

            val resolvedStatus = normalizeExamStatus(
                rawStatus = meta.status,
                hasQuestions = questionEntities.isNotEmpty()
            )

            val entity = ExamEntity(
                id = examId,
                title = meta.title,
                subject = inferredSubject,
                description = meta.description,
                examDate = meta.examDate,
                durationMinutes = meta.durationMinutes.coerceIn(1, 600),
                totalMarks = computedTotalMarks,
                passMarks = computedPassMarks,
                marksPerQuestion = meta.marksPerQuestion.coerceAtLeast(0.25),
                negativeMarkPerWrong = meta.negativeMarkPerWrong.coerceAtLeast(0.0),
                status = resolvedStatus,
                sourceFileName = fileName,
                questionCount = questionEntities.size,
                createdAt = now,
                updatedAt = now,
                courseId = finalCourseId,
                courseTitle = finalCourseTitle,
                serialNumber = meta.serialNumber.coerceAtLeast(1),
                syllabus = meta.syllabus,
                startTime = meta.startTime,
                endTime = meta.endTime
            )

            bundles.add(ParsedExamBundle(entity, questionEntities))
            totalQuestionsCount += questionEntities.size
        }

        if (bundles.isEmpty() && coursesById.isEmpty()) {
            throw WorkbookReadException(
                "No valid exams or courses found in \"$fileName\". Ensure headers include Question, Opt1, Opt2, Answer (or an Exams/Routine sheet with ExamTitle)."
            )
        }

        return ExamExcelImportResult(
            courses = coursesById.values.toList(),
            exams = bundles,
            totalQuestions = totalQuestionsCount,
            skippedRows = skippedRows,
            warnings = warnings.take(10)
        )
    }

    private fun resolveMetaForQuestion(
        examRef: String,
        hasExplicitExamCol: Boolean,
        sheetName: String,
        metaByKey: Map<String, ExamMetaRow>,
        metaByTitleNorm: Map<String, ExamMetaRow>,
        metaBySheetNorm: Map<String, ExamMetaRow>
    ): ExamMetaRow? {
        val sheetNorm = normalizeKey(sheetName)
        if (!hasExplicitExamCol) {
            metaBySheetNorm[sheetNorm]?.let { return it }
            metaByTitleNorm[sheetNorm]?.let { return it }
        }
        val refNorm = normalizeKey(examRef)
        if (refNorm.isNotBlank()) {
            metaByKey[slugId(examRef)]?.let { return it }
            metaByTitleNorm[refNorm]?.let { return it }
            metaBySheetNorm[refNorm]?.let { return it }
        }
        metaBySheetNorm[sheetNorm]?.let { return it }
        metaByTitleNorm[sheetNorm]?.let { return it }
        return null
    }

    private fun findCourseHeaderRowIndex(rows: List<TabularRow>): Int {
        val limit = minOf(rows.size, 10)
        for (i in 0 until limit) {
            val normHeaders = rows[i].cells.map { normalizeHeader(it) }
            val hasCourseTitle = normHeaders.any {
                it in setOf("coursetitle", "coursename", "course", "batch", "batchname")
            }
            val hasExamTitle = normHeaders.any {
                it in setOf("examtitle", "examname", "testname", "modeltest")
            }
            val hasCourseMeta = normHeaders.any {
                it in setOf("courseid", "subtitle", "sourceurl", "fileurl", "enrolled", "description")
            }
            if (hasCourseTitle && !hasExamTitle && hasCourseMeta) return i
        }
        return -1
    }

    private fun parseCoursesSheet(
        rows: List<TabularRow>,
        headerIdx: Int,
        fileName: String
    ): List<ExamCourseEntity> {
        val headers = rows[headerIdx].cells.map { normalizeHeader(it) }
        fun col(vararg aliases: String): Int {
            for (a in aliases) {
                val idx = headers.indexOf(a)
                if (idx >= 0) return idx
            }
            return -1
        }

        val idCol = col("courseid", "id", "code")
        val titleCol = col("coursetitle", "coursename", "course", "batch", "batchname", "title", "name")
        val subtitleCol = col("subtitle", "tagline", "level")
        val descCol = col("description", "details", "note", "notes")
        val urlCol = col("sourceurl", "fileurl", "driveurl", "link", "url")
        val enrolledCol = col("enrolled", "isenrolled", "active")

        val now = System.currentTimeMillis()
        val list = mutableListOf<ExamCourseEntity>()
        for (i in (headerIdx + 1) until rows.size) {
            val cells = rows[i].cells
            if (cells.all { it.isBlank() }) continue
            fun get(idx: Int): String = if (idx in cells.indices) ImportNormalization.cleanInvisibleChars(cells[idx]).trim() else ""

            val title = get(titleCol)
            if (title.isBlank()) continue
            val rawId = ImportNormalization.normalizeId(get(idCol))
            val id = if (rawId.isNotBlank()) toExamCourseId(rawId) else toExamCourseId(title)
            val enrolledText = get(enrolledCol).lowercase(Locale.US)
            val isEnrolled = enrolledText in setOf("yes", "true", "1", "enrolled")

            list.add(
                ExamCourseEntity(
                    id = id,
                    title = title,
                    subtitle = get(subtitleCol),
                    description = get(descCol),
                    isEnrolled = isEnrolled,
                    sourceUrl = get(urlCol),
                    sourceFileName = fileName,
                    createdAt = now,
                    updatedAt = now
                )
            )
        }
        return list
    }

    private fun findExamMetaHeaderRowIndex(rows: List<TabularRow>): Int {
        val limit = minOf(rows.size, 10)
        for (i in 0 until limit) {
            val normHeaders = rows[i].cells.map { normalizeHeader(it) }
            val hasTitle = normHeaders.any {
                it in setOf("examtitle", "examname", "title", "exam", "name", "testname", "modeltest")
            }
            val hasMetaExtra = normHeaders.any {
                it in setOf(
                    "duration", "durationminutes", "time", "timeminutes",
                    "totalmarks", "marks", "passmarks", "passmark",
                    "negativemark", "negativemarking", "penalty",
                    "sheet", "sheetname", "examdate", "runningdate", "livedate", "activedate", "date", "subject", "status",
                    "serial", "serialno", "syllabus", "starttime", "endtime"
                )
            }
            if (hasTitle && hasMetaExtra) return i
        }
        return -1
    }

    private fun findQuestionHeaderRowIndex(rows: List<TabularRow>): Int {
        val limit = minOf(rows.size, 10)
        for (i in 0 until limit) {
            val normHeaders = rows[i].cells.map { normalizeHeader(it) }
            val hasQuestion = normHeaders.any { it in setOf("question", "prompt", "q", "questiontext") }
            val hasOption = normHeaders.any {
                it in setOf("opt1", "option1", "optiona", "a", "choice1", "choicea")
            }
            val hasAnswer = normHeaders.any { it in setOf("answer", "ans", "correct", "correctanswer", "key") }
            if (hasQuestion && (hasOption || hasAnswer)) return i
        }
        return -1
    }

    private fun parseExamMetaSheet(
        rows: List<TabularRow>,
        headerIdx: Int,
        defaultCourseTitle: String,
        coursesById: Map<String, ExamCourseEntity>,
        coursesByTitleNorm: Map<String, ExamCourseEntity>
    ): List<ExamMetaRow> {
        val headers = rows[headerIdx].cells.map { normalizeHeader(it) }
        fun col(vararg aliases: String): Int {
            for (a in aliases) {
                val idx = headers.indexOf(a)
                if (idx >= 0) return idx
            }
            return -1
        }

        val idCol = col("examid", "id", "code")
        val titleCol = col("examtitle", "examname", "title", "exam", "name", "testname", "modeltest")
        val courseIdCol = col("courseid", "batchid")
        val courseCol = col("coursetitle", "coursename", "course", "batch", "batchname", "series")
        val serialCol = col("serial", "serialno", "sl", "order", "examno", "seq")
        val subjectCol = col("subject", "category", "topic")
        val sheetCol = col("sheetname", "sheet", "tab", "questionsheet")
        val durationCol = col("durationminutes", "duration", "timeminutes", "time", "minutes")
        val totalMarksCol = col("totalmarks", "marks", "fullmarks")
        val passMarksCol = col("passmarks", "passmark", "passingmarks")
        val passPercentCol = col("passpercent", "passpercentage")
        val markPerQCol = col("marksperquestion", "markperq", "markperquestion", "eachmark", "point")
        val negCol = col("negativemark", "negativemarking", "negative", "penalty", "deduction")
        val dateCol = col("runningdate", "examdate", "livedate", "activedate", "date", "scheduledate", "schedule")
        val startTimeCol = col("starttime", "start", "from", "opensat")
        val endTimeCol = col("endtime", "end", "until", "closesat")
        val syllabusCol = col("syllabus", "topics", "portion", "chapters")
        val descCol = col("description", "instructions", "note", "notes")
        val statusCol = col("status", "state", "type", "phase")

        val results = mutableListOf<ExamMetaRow>()
        val usedKeys = hashSetOf<String>()
        var autoSerial = 1
        for (i in (headerIdx + 1) until rows.size) {
            val cells = rows[i].cells
            if (cells.all { it.isBlank() }) continue
            fun get(idx: Int): String = if (idx in cells.indices) ImportNormalization.cleanInvisibleChars(cells[idx]).trim() else ""

            val title = get(titleCol)
            if (title.isBlank()) continue

            val rawId = ImportNormalization.normalizeId(get(idCol))
            val rawCourseId = ImportNormalization.normalizeId(get(courseIdCol))
            val explicitCourseColTitle = get(courseCol)
            val normalizedCandidateId = if (rawCourseId.isNotBlank()) toExamCourseId(rawCourseId) else ""
            val rawCourseTitle = explicitCourseColTitle.ifBlank {
                coursesById[rawCourseId]?.title
                    ?: coursesById[normalizedCandidateId]?.title
                    ?: coursesByTitleNorm[normalizeKey(rawCourseId)]?.title
                    ?: defaultCourseTitle
            }
            val resolvedCourseId = when {
                rawCourseId.isNotBlank() && coursesById.containsKey(rawCourseId) -> rawCourseId
                normalizedCandidateId.isNotBlank() && coursesById.containsKey(normalizedCandidateId) -> normalizedCandidateId
                rawCourseId.isNotBlank() && coursesByTitleNorm.containsKey(normalizeKey(rawCourseId)) ->
                    coursesByTitleNorm[normalizeKey(rawCourseId)]!!.id
                rawCourseId.isNotBlank() -> normalizedCandidateId
                coursesByTitleNorm.containsKey(normalizeKey(rawCourseTitle)) ->
                    coursesByTitleNorm[normalizeKey(rawCourseTitle)]!!.id
                else -> toExamCourseId(rawCourseTitle)
            }

            val sheetVal = get(sheetCol)
            val courseSlug = slugId(resolvedCourseId.removePrefix("exam_course_"))
            val baseKey = when {
                rawId.isNotBlank() -> slugId(rawId)
                rawCourseId.isNotBlank() || explicitCourseColTitle.isNotBlank() -> "${courseSlug}_${slugId(title)}"
                else -> slugId(title)
            }
            val key = if (usedKeys.add(baseKey)) {
                baseKey
            } else {
                val disambig = if (sheetVal.isNotBlank()) "${baseKey}_${slugId(sheetVal)}" else "${baseKey}_${i + 1}"
                usedKeys.add(disambig)
                disambig
            }
            val examId = "exam_$key"

            val serial = parsePositiveInt(get(serialCol)) ?: autoSerial
            autoSerial = maxOf(autoSerial + 1, serial + 1)

            val duration = parsePositiveInt(get(durationCol)) ?: 30
            val marksPerQ = parsePositiveDouble(get(markPerQCol)) ?: 1.0
            val negMark = parseNonNegativeDouble(get(negCol)) ?: 0.0
            val totalMarks = parsePositiveDouble(get(totalMarksCol))
            val passMarks = parsePositiveDouble(get(passMarksCol))
            val passPercent = parsePositiveDouble(get(passPercentCol))

            results.add(
                ExamMetaRow(
                    key = key,
                    examId = examId,
                    title = title,
                    subject = get(subjectCol).ifBlank { "General" },
                    courseId = resolvedCourseId,
                    courseTitle = rawCourseTitle,
                    serialNumber = serial,
                    sheetName = sheetVal,
                    durationMinutes = duration,
                    totalMarksOverride = totalMarks,
                    passMarksOverride = passMarks,
                    passPercentOverride = passPercent,
                    marksPerQuestion = marksPerQ,
                    negativeMarkPerWrong = negMark,
                    examDate = get(dateCol),
                    startTime = get(startTimeCol),
                    endTime = get(endTimeCol),
                    syllabus = get(syllabusCol),
                    description = get(descCol),
                    status = get(statusCol)
                )
            )
        }
        return results
    }

    private data class ParsedQuestionSheetResult(
        val questions: List<RawQuestionRow>,
        val hasExplicitExamCol: Boolean,
        val skippedCount: Int,
        val warnings: List<String>
    )

    private fun parseQuestionSheet(
        sheet: ParsedSheetData,
        headerIdx: Int,
        defaultExamTitle: String,
        defaultCourseTitle: String
    ): ParsedQuestionSheetResult {
        val headers = sheet.rows[headerIdx].cells.map { normalizeHeader(it) }
        fun col(vararg aliases: String): Int {
            for (a in aliases) {
                val idx = headers.indexOf(a)
                if (idx >= 0) return idx
            }
            return -1
        }

        val idCol = col("id", "no", "qno")
        val courseCol = col("course", "coursetitle", "coursename", "batch", "series")
        val serialCol = col("serial", "serialno", "sl", "order", "examno")
        val statusCol = col("status", "state", "phase")
        val dateCol = col("runningdate", "examdate", "livedate", "activedate", "date", "scheduledate")
        val syllabusCol = col("syllabus", "topics")
        val examCol = col("examtitle", "exam", "examname", "examid", "testname", "modeltest", "set")
        val questionCol = col("question", "prompt", "q", "questiontext")
        val opt1Col = col("opt1", "option1", "optiona", "a", "choice1", "choicea")
        val opt2Col = col("opt2", "option2", "optionb", "b", "choice2", "choiceb")
        val opt3Col = col("opt3", "option3", "optionc", "c", "choice3", "choicec")
        val opt4Col = col("opt4", "option4", "optiond", "d", "choice4", "choiced")
        val opt5Col = col("opt5", "option5", "optione", "e", "choice5", "choicee")
        val answerCol = col("answer", "ans", "correct", "correctanswer", "key")
        val expCol = col("explanation", "solution", "note", "notes", "rationale")
        val stemCol = col("stem", "passage", "context")
        val subjectCol = col("subject", "topic", "category", "filter1", "section")
        val marksCol = col("marks", "mark", "points", "point")

        val questions = mutableListOf<RawQuestionRow>()
        val warnings = mutableListOf<String>()
        var skipped = 0

        for (i in (headerIdx + 1) until sheet.rows.size) {
            val row = sheet.rows[i]
            val cells = row.cells
            if (cells.all { it.isBlank() }) continue
            fun get(idx: Int): String = if (idx in cells.indices) ImportNormalization.cleanInvisibleChars(cells[idx]).trim() else ""

            val questionText = get(questionCol)
            if (questionText.isBlank()) {
                skipped++
                continue
            }

            val opt1 = get(opt1Col)
            val opt2 = get(opt2Col)
            val opt3 = get(opt3Col)
            val opt4 = get(opt4Col)
            val opt5 = get(opt5Col)
            val rawAns = get(answerCol)

            val resolvedAnswer = resolveExamAnswer(listOf(opt1, opt2, opt3, opt4, opt5), rawAns)
            if (resolvedAnswer == null) {
                skipped++
                if (warnings.size < 6) {
                    warnings.add("Sheet \"${sheet.sheetName}\" row ${row.oneBasedRowNumber}: Invalid or missing answer '$rawAns'.")
                }
                continue
            }

            val examRef = get(examCol).ifBlank { defaultExamTitle }
            val rawId = ImportNormalization.normalizeId(get(idCol))
            questions.add(
                RawQuestionRow(
                    examRef = examRef,
                    courseRef = get(courseCol).ifBlank { defaultCourseTitle },
                    serialHint = parsePositiveInt(get(serialCol)),
                    statusHint = get(statusCol),
                    dateHint = get(dateCol),
                    syllabusHint = get(syllabusCol),
                    rowOrder = questions.size,
                    rowId = rawId,
                    question = questionText,
                    opt1 = opt1,
                    opt2 = opt2,
                    opt3 = opt3,
                    opt4 = opt4,
                    opt5 = opt5,
                    answer = resolvedAnswer,
                    explanation = get(expCol).ifBlank { null },
                    stem = get(stemCol).ifBlank { null },
                    subject = get(subjectCol),
                    marksOverride = parsePositiveDouble(get(marksCol))
                )
            )
        }

        return ParsedQuestionSheetResult(
            questions = questions,
            hasExplicitExamCol = examCol >= 0,
            skippedCount = skipped,
            warnings = warnings
        )
    }

    private fun resolveExamAnswer(options: List<String>, rawAnswer: String): String? {
        val cleaned = ImportNormalization.cleanInvisibleChars(rawAnswer).trim()
        if (cleaned.isEmpty()) return null

        val norm = cleaned.uppercase(Locale.US)
            .removePrefix("OPTION")
            .removePrefix("OPT")
            .trim()
            .trimEnd('.', ')', ':')

        val slotIndex = when (norm) {
            "A", "1", "1.0" -> 0
            "B", "2", "2.0" -> 1
            "C", "3", "3.0" -> 2
            "D", "4", "4.0" -> 3
            "E", "5", "5.0" -> 4
            else -> -1
        }
        if (slotIndex in options.indices && options[slotIndex].isNotBlank()) {
            return options[slotIndex]
        }

        // Exact (case-insensitive) text match against any non-blank option
        val exactMatch = options.firstOrNull { it.isNotBlank() && it.equals(cleaned, ignoreCase = true) }
        if (exactMatch != null) return exactMatch

        // Fallback if at least two options exist
        return if (options.count { it.isNotBlank() } >= 2) cleaned else null
    }

    private fun normalizeExamStatus(
        rawStatus: String,
        hasQuestions: Boolean
    ): String {
        val cleaned = rawStatus.trim().lowercase(Locale.US)
        return when (cleaned) {
            "running", "live", "active", "ongoing" -> "Running"
            "archive", "archived", "past", "ended", "closed", "finished" -> "Archive"
            "upcoming", "scheduled", "draft" -> "Upcoming"
            else -> if (hasQuestions) "Running" else "Upcoming"
        }
    }

    private fun normalizeHeader(raw: String): String {
        return ImportNormalization.cleanInvisibleChars(raw)
            .lowercase(Locale.US)
            .substringBefore(':')
            .replace(Regex("[^a-z0-9]"), "")
    }

    private fun normalizeKey(raw: String): String {
        return ImportNormalization.cleanInvisibleChars(raw)
            .trim()
            .lowercase(Locale.US)
            .replace(Regex("\\s+"), " ")
    }

    private fun slugId(raw: String): String {
        val cleaned = raw.trim().lowercase(Locale.US)
            .replace(Regex("[^a-z0-9\\u0980-\\u09FF]+"), "_")
            .trim('_')
        return if (cleaned.isNotBlank()) cleaned.take(64) else "exam_${raw.hashCode().toUInt()}"
    }

    private fun toExamCourseId(raw: String): String {
        val cleaned = slugId(raw)
        return if (cleaned.startsWith("exam_course_")) cleaned else "exam_course_$cleaned"
    }

    private fun isGenericSheetName(name: String): Boolean {
        val n = normalizeHeader(name)
        return n == "sheet1" || n == "sheet" || n == "csv" || n == "questions"
    }

    private fun isGenericWorkbookTitle(title: String): Boolean {
        val n = normalizeHeader(title)
        return n.isBlank() || n.startsWith("importedexam") || n == "exams" || n == "exam" || n == "schedule" || n == "routine"
    }

    private fun parsePositiveInt(raw: String): Int? {
        val cleaned = raw.replace(Regex("[^0-9.]"), "")
        return cleaned.toDoubleOrNull()?.roundToInt()?.takeIf { it > 0 }
    }

    private fun parsePositiveDouble(raw: String): Double? {
        val cleaned = raw.replace(Regex("[^0-9.]"), "")
        return cleaned.toDoubleOrNull()?.takeIf { it > 0.0 }
    }

    private fun parseNonNegativeDouble(raw: String): Double? {
        val cleaned = raw.replace(Regex("[^0-9.]"), "")
        return cleaned.toDoubleOrNull()?.takeIf { it >= 0.0 }
    }

    /**
     * Generates a ready-to-edit CSV template (opens directly in Microsoft Excel / Google Sheets)
     * demonstrating Course grouping, Serial order, Routine metadata, Status (Running/Archive), and Questions.
     */
    fun generateSampleTemplateCsv(): String {
        return buildString {
            appendLine("Id,Course,Serial,ExamTitle,Subject,Status,RunningDate,Syllabus,Question,Opt1,Opt2,Opt3,Opt4,Answer,Explanation,Marks")
            appendLine("1,\"BCS & Bank Batch\",1,\"BCS Model Test 01\",\"English\",\"Running\",\"2026-11-27\",\"Vocabulary & Language Movement\",\"What is the synonym of 'Ephemeral'?\",\"Permanent\",\"Short-lived\",\"Ancient\",\"Massive\",\"B\",\"Ephemeral means lasting for a very short time.\",1")
            appendLine("2,\"BCS & Bank Batch\",1,\"BCS Model Test 01\",\"Bangladesh Affairs\",\"Running\",\"2026-11-27\",\"Vocabulary & Language Movement\",\"In which year did the Language Movement take place?\",\"1947\",\"1952\",\"1969\",\"1971\",\"B\",\"The Bengali Language Movement reached its climax on 21 February 1952.\",1")
            appendLine("3,\"BCS & Bank Batch\",2,\"Vocabulary Quick Test\",\"Vocabulary\",\"Archive\",\"2026-11-20\",\"Core Synonyms & Antonyms\",\"Choose the antonym of 'Mitigate':\",\"Alleviate\",\"Aggravate\",\"Soften\",\"Reduce\",\"B\",\"Mitigate means to make less severe; aggravate means to make worse.\",1")
        }
    }
}
