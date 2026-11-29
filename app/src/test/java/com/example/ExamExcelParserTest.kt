package com.example

import com.example.data.parser.ExamExcelParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ExamExcelParserTest {

    @Test
    fun parseSampleTemplateCsvGroupsMultipleExams() {
        val csv = ExamExcelParser.generateSampleTemplateCsv()
        val result = ExamExcelParser.parseFromBytes(csv.toByteArray(Charsets.UTF_8), "Sample_Exams.csv")

        assertEquals(2, result.exams.size)
        assertEquals(3, result.totalQuestions)

        val bcs = result.exams.first { it.exam.title == "BCS Model Test 01" }
        assertEquals(2, bcs.questions.size)
        assertEquals("Short-lived", bcs.questions[0].answer)
        assertEquals("1952", bcs.questions[1].answer)

        val vocab = result.exams.first { it.exam.title == "Vocabulary Quick Test" }
        assertEquals(1, vocab.questions.size)
        assertEquals("Aggravate", vocab.questions[0].answer)
    }

    @Test
    fun parseScheduleOnlyIndexSheetListsExams() {
        val csv = """
            ExamTitle,Subject,Duration,TotalMarks,PassMarks,NegativeMark,Date,Description
            46th BCS Preliminary,Full Syllabus,120,200,110,0.5,2026-12-10,Full model test
            Bank Math Sprint,Mathematics,45,50,25,0.25,2026-12-15,Speed test
        """.trimIndent()

        val result = ExamExcelParser.parseFromBytes(csv.toByteArray(Charsets.UTF_8), "Schedule.csv")
        assertEquals(2, result.exams.size)
        assertEquals(0, result.totalQuestions)

        val bcs = result.exams[0].exam
        assertEquals("46th BCS Preliminary", bcs.title)
        assertEquals(120, bcs.durationMinutes)
        assertEquals(200.0, bcs.totalMarks, 0.001)
        assertEquals(110.0, bcs.passMarks, 0.001)
        assertEquals(0.5, bcs.negativeMarkPerWrong, 0.001)
        assertEquals("2026-12-10", bcs.examDate)
        assertEquals("Upcoming", bcs.status)
    }

    @Test
    fun parseMasterWorkbookXlsxLinksExamsSheetWithQuestionSheet() {
        val xlsxBytes = buildMinimalXlsx(
            sheets = listOf(
                "Exams" to listOf(
                    listOf("ExamTitle", "Subject", "Duration", "MarksPerQuestion", "NegativeMark", "SheetName", "Date"),
                    listOf("English Test 01", "English", "20", "2", "0.5", "EngQ", "2026-12-01")
                ),
                "EngQ" to listOf(
                    listOf("Id", "Question", "Opt1", "Opt2", "Opt3", "Opt4", "Answer", "Explanation"),
                    listOf("1", "Synonym of Lucid?", "Clear", "Dark", "Heavy", "Slow", "A", "Lucid means clear."),
                    listOf("2", "Antonym of Candid?", "Frank", "Deceitful", "Open", "Honest", "2", "Candid means honest.")
                )
            )
        )

        val result = ExamExcelParser.parseFromBytes(xlsxBytes, "Master_Exams.xlsx")
        assertEquals(1, result.exams.size)
        val bundle = result.exams.first()
        assertEquals("English Test 01", bundle.exam.title)
        assertEquals(20, bundle.exam.durationMinutes)
        assertEquals(4.0, bundle.exam.totalMarks, 0.001)
        assertEquals(0.5, bundle.exam.negativeMarkPerWrong, 0.001)
        assertEquals(2, bundle.questions.size)
        assertTrue(bundle.questions[0].answer == "Clear")
        assertTrue(bundle.questions[1].answer == "Deceitful")
    }

    @Test
    fun parseCourseCatalogAndRoutineWorkbook() {
        val xlsxBytes = buildMinimalXlsx(
            sheets = listOf(
                "Courses" to listOf(
                    listOf("CourseId", "CourseTitle", "Subtitle", "Enrolled"),
                    listOf("bcs47", "47th BCS Batch", "Full Model Test Series", "Yes"),
                    listOf("bank26", "Combined Bank Batch", "Math and English", "No")
                ),
                "Routine" to listOf(
                    listOf("Serial", "Course", "ExamTitle", "Subject", "Status", "Date", "StartTime", "EndTime", "Syllabus", "Duration", "NegativeMark", "SheetName"),
                    listOf("1", "47th BCS Batch", "Live Test 01", "English", "Running", "2026-11-25", "10:00 AM", "10:00 PM", "Vocabulary & Idioms", "20", "0.25", "LiveQ"),
                    listOf("2", "47th BCS Batch", "Past Test 00", "GK", "Archive", "2026-11-18", "", "", "Liberation War", "25", "0.5", "PastQ"),
                    listOf("1", "Combined Bank Batch", "Upcoming Test 01", "Math", "Upcoming", "2026-12-05", "08:00 PM", "09:00 PM", "Arithmetic", "30", "0.25", "")
                ),
                "LiveQ" to listOf(
                    listOf("Id", "Question", "Opt1", "Opt2", "Answer", "Explanation"),
                    listOf("1", "Capital of Bangladesh?", "Dhaka", "Khulna", "A", "Dhaka is the capital.")
                ),
                "PastQ" to listOf(
                    listOf("Id", "Question", "Opt1", "Opt2", "Answer"),
                    listOf("1", "2 + 2 = ?", "3", "4", "B")
                )
            )
        )

        val result = ExamExcelParser.parseFromBytes(xlsxBytes, "Batches.xlsx")
        assertEquals(2, result.courses.size)
        val bcsCourse = result.courses.first { it.title == "47th BCS Batch" }
        val bankCourse = result.courses.first { it.title == "Combined Bank Batch" }
        assertTrue(bcsCourse.isEnrolled)
        assertTrue(!bankCourse.isEnrolled)

        assertEquals(3, result.exams.size)
        val liveExam = result.exams.first { it.exam.title == "Live Test 01" }.exam
        val pastExam = result.exams.first { it.exam.title == "Past Test 00" }.exam
        val upcomingExam = result.exams.first { it.exam.title == "Upcoming Test 01" }.exam

        assertEquals(bcsCourse.id, liveExam.courseId)
        assertEquals(1, liveExam.serialNumber)
        assertEquals("Running", liveExam.status)
        assertEquals("Vocabulary & Idioms", liveExam.syllabus)
        assertEquals("10:00 AM", liveExam.startTime)

        assertEquals("Archive", pastExam.status)
        assertEquals(2, pastExam.serialNumber)

        assertEquals(bankCourse.id, upcomingExam.courseId)
        assertEquals("Upcoming", upcomingExam.status)

        val answers = mapOf("q1" to "Dhaka", "q2" to "4")
        val encoded = com.example.data.model.ExamCodec.encodeAnswersJson(answers)
        val decoded = com.example.data.model.ExamCodec.decodeAnswersJson(encoded)
        assertEquals(answers, decoded)
    }

    @Test
    fun parseRunningDateHeaderAndResolveAutomaticLifecycle() {
        val xlsxBytes = buildMinimalXlsx(
            sheets = listOf(
                "Routine" to listOf(
                    listOf("Serial", "ExamTitle", "Subject", "RunningDate", "Status", "Duration", "SheetName"),
                    listOf("1", "Scheduled Exam", "Bangla", "2026-11-27", "", "30", "QSheet1"),
                    listOf("2", "Forced Archive Exam", "English", "2026-11-27", "Archive", "30", "QSheet2")
                ),
                "QSheet1" to listOf(
                    listOf("Id", "Question", "Opt1", "Opt2", "Answer"),
                    listOf("1", "Test question 1?", "Yes", "No", "A")
                ),
                "QSheet2" to listOf(
                    listOf("Id", "Question", "Opt1", "Opt2", "Answer"),
                    listOf("1", "Test question 2?", "True", "False", "B")
                )
            )
        )

        val result = ExamExcelParser.parseFromBytes(xlsxBytes, "RunningDate_Test.xlsx")
        assertEquals(2, result.exams.size)

        val scheduled = result.exams[0].exam
        assertEquals("2026-11-27", scheduled.examDate)
        assertEquals(1, scheduled.questionCount)

        val dayBounds = com.example.data.model.ExamCodec.parseExamDayBounds(scheduled.examDate)
        assertTrue(dayBounds != null)
        val (dayStart, dayEnd) = dayBounds!!

        // Before RunningDate -> Upcoming (Routine only)
        assertEquals(
            "Upcoming",
            com.example.data.model.ExamCodec.resolveEffectiveCategory(scheduled, dayStart - 1L)
        )
        // On RunningDate (start, mid-day, end) -> Running
        assertEquals(
            "Running",
            com.example.data.model.ExamCodec.resolveEffectiveCategory(scheduled, dayStart)
        )
        assertEquals(
            "Running",
            com.example.data.model.ExamCodec.resolveEffectiveCategory(scheduled, (dayStart + dayEnd) / 2L)
        )
        assertEquals(
            "Running",
            com.example.data.model.ExamCodec.resolveEffectiveCategory(scheduled, dayEnd)
        )
        // Next day onwards -> Archive
        assertEquals(
            "Archive",
            com.example.data.model.ExamCodec.resolveEffectiveCategory(scheduled, dayEnd + 1L)
        )

        // Explicit Archive status always stays Archive even on RunningDate
        val forcedArchive = result.exams[1].exam
        assertEquals(
            "Archive",
            com.example.data.model.ExamCodec.resolveEffectiveCategory(forcedArchive, dayStart + 1000L)
        )
    }

    @Test
    fun parseStrictThreeTierWorkbookWithOptionalOpt5AndDateLifecycle() {
        val xlsxBytes = buildMinimalXlsx(
            sheets = listOf(
                "Sheet1" to listOf(
                    listOf("CourseId", "CourseTitle", "Description"),
                    listOf("BCS47", "47th BCS Batch", "Complete BCS model test series"),
                    listOf("BANK26", "Combined Bank 2026", "Senior officer & officer math/english")
                ),
                "Sheet2" to listOf(
                    listOf("CourseID", "ExamTitle", "Subject", "RunningDate", "Duration", "MarksPerQuestion", "NegativeMark", "Syllabus", "SheetName"),
                    listOf("BCS47", "Model Test 01", "English", "2026-12-10", "40", "1", "0.25", "Grammar & Vocab", "BCS_Q1"),
                    listOf("BANK26", "Model Test 01", "Math", "2026-12-12", "30", "2", "0.5", "Arithmetic", "BANK_Q1")
                ),
                "BCS_Q1" to listOf(
                    listOf("Id", "Question", "Opt1", "Opt2", "Opt3", "Opt4", "Opt5", "Ans", "Explanation", "Stem"),
                    listOf("BCS_Q1_1", "Synonym of Lucid?", "Clear", "Vague", "Dark", "Heavy", "", "A", "Lucid means clear.", "Read carefully."),
                    listOf("BCS_Q1_2", "Five-option question?", "Opt A", "Opt B", "Opt C", "Opt D", "Opt E", "E", "Fifth option is correct.", "")
                ),
                "BANK_Q1" to listOf(
                    listOf("Id", "Question", "Opt1", "Opt2", "Opt3", "Opt4", "Opt5", "Ans", "Explanation", "Stem"),
                    listOf("BANK_Q1_1", "10 + 15 = ?", "20", "25", "30", "35", "", "B", "Simple addition.", "")
                )
            )
        )

        val result = ExamExcelParser.parseFromBytes(xlsxBytes, "Strict_Three_Tier.xlsx")
        assertEquals(2, result.courses.size)
        assertEquals(2, result.exams.size)
        assertEquals(3, result.totalQuestions)

        val bcsCourse = result.courses.first { it.title == "47th BCS Batch" }
        val bankCourse = result.courses.first { it.title == "Combined Bank 2026" }
        assertEquals("Complete BCS model test series", bcsCourse.description)

        val bcsBundle = result.exams.first { it.exam.courseId == bcsCourse.id }
        val bankBundle = result.exams.first { it.exam.courseId == bankCourse.id }

        // Even with identical ExamTitle ("Model Test 01"), distinct CourseIDs produce non-colliding exam IDs
        assertTrue(bcsBundle.exam.id != bankBundle.exam.id)
        assertEquals(40, bcsBundle.exam.durationMinutes)
        assertEquals(0.25, bcsBundle.exam.negativeMarkPerWrong, 0.001)
        assertEquals("Grammar & Vocab", bcsBundle.exam.syllabus)

        // Optional Opt5 behavior + unique question Id preservation
        val q1 = bcsBundle.questions[0]
        val q2 = bcsBundle.questions[1]
        assertTrue(q1.id.endsWith("_q_bcs_q1_1"))
        assertEquals("", q1.opt5)
        assertEquals("Clear", q1.answer)
        assertEquals("Read carefully.", q1.stem)
        assertEquals("Opt E", q2.opt5)
        assertEquals("Opt E", q2.answer)

        // Strict RunningDate lifecycle check
        val bounds = com.example.data.model.ExamCodec.parseExamDayBounds(bcsBundle.exam.examDate)!!
        assertEquals("Upcoming", com.example.data.model.ExamCodec.resolveEffectiveCategory(bcsBundle.exam, bounds.first - 1L))
        assertEquals("Running", com.example.data.model.ExamCodec.resolveEffectiveCategory(bcsBundle.exam, bounds.first + 1000L))
        assertEquals("Archive", com.example.data.model.ExamCodec.resolveEffectiveCategory(bcsBundle.exam, bounds.second + 1L))
    }

    private fun buildMinimalXlsx(sheets: List<Pair<String, List<List<String>>>>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            fun put(name: String, xml: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(xml.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }

            val workbookSheetsXml = sheets.mapIndexed { idx, (name, _) ->
                """<sheet name="$name" sheetId="${idx + 1}" r:id="rId${idx + 1}"/>"""
            }.joinToString("")

            put(
                "xl/workbook.xml",
                """<?xml version="1.0" encoding="UTF-8"?>
                <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                          xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                    <sheets>$workbookSheetsXml</sheets>
                </workbook>""".trimIndent()
            )

            val relsXml = sheets.mapIndexed { idx, _ ->
                """<Relationship Id="rId${idx + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${idx + 1}.xml"/>"""
            }.joinToString("")

            put(
                "xl/_rels/workbook.xml.rels",
                """<?xml version="1.0" encoding="UTF-8"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                    $relsXml
                </Relationships>""".trimIndent()
            )

            sheets.forEachIndexed { idx, (_, rows) ->
                val rowsXml = rows.mapIndexed { rIdx, cells ->
                    val cellsXml = cells.mapIndexed { cIdx, value ->
                        val colLetter = ('A'.code + cIdx).toChar()
                        val escaped = value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                        """<c r="$colLetter${rIdx + 1}" t="inlineStr"><is><t>$escaped</t></is></c>"""
                    }.joinToString("")
                    """<row r="${rIdx + 1}">$cellsXml</row>"""
                }.joinToString("")

                put(
                    "xl/worksheets/sheet${idx + 1}.xml",
                    """<?xml version="1.0" encoding="UTF-8"?>
                    <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                        <sheetData>$rowsXml</sheetData>
                    </worksheet>""".trimIndent()
                )
            }
        }
        return baos.toByteArray()
    }
}
