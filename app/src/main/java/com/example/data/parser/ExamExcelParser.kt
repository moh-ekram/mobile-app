package com.example.data.parser

import com.example.data.model.ExamCourseEntity
import com.example.data.model.ExamEntity
import com.example.data.model.ExamQuestionEntity
import java.io.ByteArrayInputStream
import java.util.Locale
import kotlin.math.roundToInt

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
 * Supported Workbook Styles (auto-detected):
 * 1) Full Exam Course Workbook (Recommended):
 *    - Optional "Courses" sheet: CourseId, CourseTitle, Subtitle, Description, SourceUrl, Enrolled
 *    - "Exams" / "Routine" / "Schedule" sheet:
 *        Serial, Course, ExamTitle, Subject, Status (Running/Archive/Upcoming), Date,
 *        StartTime, EndTime, Duration, MarksPerQuestion, NegativeMark, PassMarks, Syllabus, SheetName
 *    - Question sheets matching SheetName or one shared "Questions" sheet with ExamTitle column.
 * 2) Multi-Sheet Workbook (1 Sheet = 1 Exam):
 *    - Workbook name becomes the Exam Course; each tab becomes an Exam in serial order.
 * 3) Single-Sheet / CSV Multi-Exam:
 *    - Rows grouped by Course + ExamTitle automatically.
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
        val questionSheets = mutableListOf<ParsedSheetData>()
        var nextAutoSerial = 1

        // Pass 1: Classify sheets into Courses sheet, Exam Index/Routine sheets, vs Question sheets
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
                isCourseSheet -> {
                    val parsedCourses = parseCoursesSheet(nonEmptyRows, courseHeaderIdx, fileName)
                    for (c in parsedCourses) {
                        coursesById[c.id] = c
                        coursesByTitleNorm[normalizeKey(c.title)] = c
                    }
                }
                isIndexSheet -> {
                    val parsedMetas = parseExamMetaSheet(
                        rows = nonEmptyRows,
                        headerIdx = metaHeaderIdx,
                        defaultCourseTitle = defaultCourseTitle,
                        coursesById = coursesById,
                        coursesByTitleNorm = coursesByTitleNorm
                    )
                    for (meta in parsedMetas) {
                        metaByKey[meta.key] = meta
                        metaByTitleNorm[normalizeKey(meta.title)] = meta
                        if (meta.sheetName.isNotBlank()) {
                            metaBySheetNorm[normalizeKey(meta.sheetName)] = meta
                        }
                        if (meta.serialNumber >= nextAutoSerial) {
                            nextAutoSerial = meta.serialNumber + 1
                        }
                    }
                }
                questionHeaderIdx >= 0 -> {
                    questionSheets.add(ParsedSheetData(sheet.sheetName, nonEmptyRows))
                }
                else -> {
                    warnings.add("Sheet \"${sheet.sheetName}\" skipped (no Question, Routine, or Course header found).")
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
                        status = q.statusHint.ifBlank { "Running" }
                    )
                    metaByKey[targetKey] = autoMeta
                    metaByTitleNorm[normalizeKey(title)] = autoMeta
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

            val questionEntities = rawQuestions.mapIndexed { idx, rq ->
                val qMarks = rq.marksOverride ?: meta.marksPerQuestion
                val qId = "${examId}_q_${rq.rowId.ifBlank { (idx + 1).toString() }}"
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
        sheetName: String,
        metaByKey: Map<String, ExamMetaRow>,
        metaByTitleNorm: Map<String, ExamMetaRow>,
        metaBySheetNorm: Map<String, ExamMetaRow>
    ): ExamMetaRow? {
        val refNorm = normalizeKey(examRef)
        if (refNorm.isNotBlank()) {
            metaByKey[slugId(examRef)]?.let { return it }
            metaByTitleNorm[refNorm]?.let { return it }
            metaBySheetNorm[refNorm]?.let { return it }
        }
        val sheetNorm = normalizeKey(sheetName)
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
            val id = if (rawId.isNotBlank()) "exam_course_${slugId(rawId)}" else "exam_course_${slugId(title)}"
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
        var autoSerial = 1
        for (i in (headerIdx + 1) until rows.size) {
            val cells = rows[i].cells
            if (cells.all { it.isBlank() }) continue
            fun get(idx: Int): String = if (idx in cells.indices) ImportNormalization.cleanInvisibleChars(cells[idx]).trim() else ""

            val title = get(titleCol)
            if (title.isBlank()) continue

            val rawId = ImportNormalization.normalizeId(get(idCol))
            val key = if (rawId.isNotBlank()) slugId(rawId) else slugId(title)
            val examId = if (rawId.isNotBlank()) "exam_${slugId(rawId)}" else "exam_$key"

            val rawCourseId = ImportNormalization.normalizeId(get(courseIdCol))
            val rawCourseTitle = get(courseCol).ifBlank {
                coursesById[rawCourseId]?.title
                    ?: coursesById["exam_course_${slugId(rawCourseId)}"]?.title
                    ?: defaultCourseTitle
            }
            val resolvedCourseId = when {
                rawCourseId.isNotBlank() && coursesById.containsKey(rawCourseId) -> rawCourseId
                rawCourseId.isNotBlank() -> "exam_course_${slugId(rawCourseId)}"
                coursesByTitleNorm.containsKey(normalizeKey(rawCourseTitle)) ->
                    coursesByTitleNorm[normalizeKey(rawCourseTitle)]!!.id
                else -> "exam_course_${slugId(rawCourseTitle)}"
            }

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
                    sheetName = get(sheetCol),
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

        return ParsedQuestionSheetResult(questions, skipped, warnings)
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

    private fun normalizeExamStatus(rawStatus: String, hasQuestions: Boolean): String {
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
