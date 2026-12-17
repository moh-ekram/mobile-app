package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.example.data.model.ExamAttemptEntity
import com.example.data.model.ExamCourseEntity
import com.example.data.model.ExamEntity
import com.example.data.model.ExamQuestionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ExamDao {
    // Exam Courses (Batches / Series)
    @Query("SELECT * FROM exam_courses ORDER BY isEnrolled DESC, updatedAt DESC, title ASC")
    fun getAllExamCourses(): Flow<List<ExamCourseEntity>>

    @Query("SELECT * FROM exam_courses ORDER BY isEnrolled DESC, updatedAt DESC, title ASC")
    suspend fun getAllExamCoursesList(): List<ExamCourseEntity>

    @Query("SELECT * FROM exam_courses WHERE id = :courseId LIMIT 1")
    suspend fun getExamCourseById(courseId: String): ExamCourseEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExamCourse(course: ExamCourseEntity)

    @Update
    suspend fun updateExamCourse(course: ExamCourseEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExamCourses(courses: List<ExamCourseEntity>)

    @Query("UPDATE exam_courses SET isEnrolled = :enrolled, updatedAt = :updatedAt WHERE id = :courseId")
    suspend fun setExamCourseEnrolled(courseId: String, enrolled: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM exam_courses WHERE id = :courseId")
    suspend fun deleteExamCourseById(courseId: String)

    @Query("DELETE FROM exam_courses")
    suspend fun clearAllExamCourses()

    // Individual Exams
    @Query("SELECT * FROM exams ORDER BY serialNumber ASC, examDate ASC, updatedAt DESC, title ASC")
    fun getAllExams(): Flow<List<ExamEntity>>

    @Query("SELECT * FROM exams ORDER BY serialNumber ASC, examDate ASC, updatedAt DESC, title ASC")
    suspend fun getAllExamsList(): List<ExamEntity>

    @Query("SELECT * FROM exams WHERE id = :examId LIMIT 1")
    suspend fun getExamById(examId: String): ExamEntity?

    @Query("SELECT * FROM exams WHERE courseId = :courseId ORDER BY serialNumber ASC, examDate ASC")
    suspend fun getExamsByCourseIdList(courseId: String): List<ExamEntity>

    @Query("UPDATE exams SET status = :status, updatedAt = :updatedAt WHERE id = :examId")
    suspend fun updateExamStatus(examId: String, status: String, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM exams WHERE courseId = :courseId")
    suspend fun deleteExamsByCourseId(courseId: String)

    // Exam Questions
    @Query("SELECT * FROM exam_questions WHERE examId = :examId ORDER BY orderIndex ASC")
    fun getQuestionsForExam(examId: String): Flow<List<ExamQuestionEntity>>

    @Query("SELECT * FROM exam_questions WHERE examId = :examId ORDER BY orderIndex ASC")
    suspend fun getQuestionsForExamList(examId: String): List<ExamQuestionEntity>

    @Query("SELECT * FROM exam_questions WHERE examId IN (:examIds) ORDER BY examId ASC, orderIndex ASC")
    suspend fun getQuestionsForExamsList(examIds: List<String>): List<ExamQuestionEntity>

    // Exam Attempts (Answer Scripts)
    @Query("SELECT * FROM exam_attempts ORDER BY attemptedAt DESC")
    fun getAllAttempts(): Flow<List<ExamAttemptEntity>>

    @Query("SELECT * FROM exam_attempts ORDER BY attemptedAt DESC")
    suspend fun getAllAttemptsList(): List<ExamAttemptEntity>

    @Query("SELECT COUNT(*) FROM exam_attempts WHERE examId = :examId")
    suspend fun getAttemptsCountForExam(examId: String): Int

    @Query("SELECT * FROM exam_attempts WHERE examId = :examId ORDER BY attemptedAt DESC")
    fun getAttemptsForExam(examId: String): Flow<List<ExamAttemptEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExam(exam: ExamEntity)

    @Update
    suspend fun updateExam(exam: ExamEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertQuestions(questions: List<ExamQuestionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAttempt(attempt: ExamAttemptEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAttempts(attempts: List<ExamAttemptEntity>)

    @Query("DELETE FROM exam_questions WHERE examId = :examId")
    suspend fun deleteQuestionsForExam(examId: String)

    @Query("DELETE FROM exams WHERE id = :examId")
    suspend fun deleteExamById(examId: String)

    @Query("DELETE FROM exam_attempts WHERE examCourseId = :courseId")
    suspend fun deleteAttemptsByCourseId(courseId: String)

    @Query("DELETE FROM exam_attempts")
    suspend fun clearAllAttempts()

    @Query("DELETE FROM exams")
    suspend fun clearAllExams()

    @Transaction
    suspend fun upsertExamCoursePreservingEnrollment(course: ExamCourseEntity, forceEnrolled: Boolean?) {
        val existing = getExamCourseById(course.id)
        if (existing != null) {
            val merged = course.copy(
                createdAt = existing.createdAt,
                isEnrolled = forceEnrolled ?: existing.isEnrolled
            )
            updateExamCourse(merged)
        } else {
            val inserted = course.copy(isEnrolled = forceEnrolled ?: course.isEnrolled)
            insertExamCourse(inserted)
        }
    }

    @Transaction
    suspend fun upsertExamWithQuestions(exam: ExamEntity, questions: List<ExamQuestionEntity>) {
        val existing = getExamById(exam.id)
        val mergedExam = if (existing != null) {
            val merged = exam.copy(createdAt = existing.createdAt)
            updateExam(merged)
            merged
        } else {
            insertExam(exam)
            exam
        }
        if (questions.isNotEmpty()) {
            deleteQuestionsForExam(mergedExam.id)
            insertQuestions(questions)
        }
    }
}
