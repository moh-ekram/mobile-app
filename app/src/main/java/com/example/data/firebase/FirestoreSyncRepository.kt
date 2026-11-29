package com.example.data.firebase

import android.content.Context
import android.util.Log
import com.example.R
import com.example.data.local.AppDatabase
import com.example.data.model.ArticleEntity
import com.example.data.model.CourseEntity
import com.example.data.model.ExamAttemptEntity
import com.example.data.model.ExamCourseEntity
import com.example.data.model.ExamCourseLeaderboardEntry
import com.example.data.model.ExamEntity
import com.example.data.model.ExamLeaderboardEntry
import com.example.data.model.ManagedUserRecord
import com.example.data.model.QuestionBankEntity
import com.example.data.model.UserProgressEntity
import com.example.data.model.UserSession
import com.example.data.model.VocabularyWordEntity
import kotlinx.coroutines.CancellationException
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.app
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

data class CloudProfileSyncOutcome(
    val isSuspended: Boolean = false,
    val isAdmin: Boolean = false,
    val displayName: String? = null,
    val targetExam: String? = null,
    val dailyWordGoal: Int? = null,
    val bio: String? = null
)

data class GlobalAppConfig(
    val defaultDailyWordGoal: Int = 20,
    val defaultFlipAnimation: Boolean = true,
    val defaultHaptic: Boolean = true,
    val maintenanceNotice: String = "",
    val updatedAtMs: Long = 0L
)

data class HybridSyncResult(
    val pulledCourses: Int = 0,
    val pulledWords: Int = 0,
    val pulledQb: Int = 0,
    val pulledArticles: Int = 0,
    val pushedCount: Int = 0,
    val syncedAt: Long = System.currentTimeMillis()
)

class FirestoreSyncRepository(
    context: Context,
    private val auth: FirebaseAuth = Firebase.auth,
    firestoreOverride: FirebaseFirestore? = null
) {
    private val appContext = context.applicationContext

    val firestore: FirebaseFirestore by lazy {
        firestoreOverride ?: createFirestoreInstance(appContext)
    }

    private fun createFirestoreInstance(context: Context): FirebaseFirestore {
        val dbId = try {
            context.getString(R.string.firestore_database_id).trim()
        } catch (_: Exception) {
            "(default)"
        }
        return if (dbId.isBlank() || dbId == "(default)") {
            Firebase.firestore
        } else {
            FirebaseFirestore.getInstance(Firebase.app, dbId)
        }
    }

    private fun requireUid(): String? = auth.currentUser?.uid?.takeIf { it.isNotBlank() }

    private fun isVerifiedPrimaryAdmin(user: FirebaseUser?): Boolean {
        val email = user?.email ?: return false
        return isAdminEmail(email) && user.isEmailVerified
    }

    suspend fun syncUserProfileOnLogin(
        firebaseUser: FirebaseUser,
        authMethod: String,
        localFallback: UserSession?
    ): Result<CloudProfileSyncOutcome> = withContext(Dispatchers.IO) {
        val uid = firebaseUser.uid
        val path = "users/$uid"
        val docRef = firestore.collection("users").document(uid)

        try {
            val snap = docRef.get().await()
            val verifiedAdmin = isVerifiedPrimaryAdmin(firebaseUser)
            val resolvedName = firebaseUser.displayName?.takeIf { it.isNotBlank() }
                ?: localFallback?.displayName?.takeIf { it.isNotBlank() && it != "Guest" }
                ?: firebaseUser.email?.substringBefore("@")?.takeIf { it.isNotBlank() }
                ?: firebaseUser.phoneNumber?.takeIf { it.isNotBlank() }
                ?: "Learner"

            if (!snap.exists()) {
                val payload = linkedMapOf<String, Any>(
                    "uid" to uid,
                    "displayName" to resolvedName,
                    "authMethod" to authMethod,
                    "role" to if (verifiedAdmin) "admin" else "user",
                    "isAdmin" to verifiedAdmin,
                    "isSuspended" to false,
                    "dailyWordGoal" to (localFallback?.dailyWordGoal ?: 20),
                    "targetExam" to (localFallback?.targetExam?.ifBlank { "GRE / IELTS" } ?: "GRE / IELTS"),
                    "bio" to (localFallback?.bio?.ifBlank { "Aiming for GRE 330+ and IELTS 8.0" }
                        ?: "Aiming for GRE 330+ and IELTS 8.0"),
                    "lastActiveAt" to System.currentTimeMillis(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                firebaseUser.email?.takeIf { it.isNotBlank() }?.let { payload["email"] = it }
                firebaseUser.phoneNumber?.takeIf { it.isNotBlank() }?.let { payload["phoneNumber"] = it }

                docRef.set(payload).await()
                Result.success(
                    CloudProfileSyncOutcome(
                        isSuspended = false,
                        isAdmin = verifiedAdmin || isAdminEmail(firebaseUser.email),
                        displayName = resolvedName,
                        targetExam = payload["targetExam"] as String,
                        dailyWordGoal = payload["dailyWordGoal"] as Int,
                        bio = payload["bio"] as String
                    )
                )
            } else {
                val isSuspended = snap.getBoolean("isSuspended") ?: false
                val storedAdmin = snap.getBoolean("isAdmin") ?: false
                if (!isSuspended) {
                    val updates = linkedMapOf<String, Any>(
                        "authMethod" to authMethod,
                        "lastActiveAt" to System.currentTimeMillis(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    firebaseUser.email?.takeIf { it.isNotBlank() }?.let { updates["email"] = it }
                    firebaseUser.phoneNumber?.takeIf { it.isNotBlank() }?.let { updates["phoneNumber"] = it }
                    if (verifiedAdmin && !storedAdmin) {
                        updates["isAdmin"] = true
                        updates["role"] = "admin"
                    }
                    docRef.update(updates).await()
                }
                Result.success(
                    CloudProfileSyncOutcome(
                        isSuspended = isSuspended,
                        isAdmin = storedAdmin || verifiedAdmin || isAdminEmail(firebaseUser.email),
                        displayName = snap.getString("displayName")?.takeIf { it.isNotBlank() } ?: resolvedName,
                        targetExam = snap.getString("targetExam"),
                        dailyWordGoal = snap.getLong("dailyWordGoal")?.toInt(),
                        bio = snap.getString("bio")
                    )
                )
            }
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.WRITE, path, auth)
            Result.failure(e)
        }
    }

    suspend fun updateUserProfileFields(
        displayName: String,
        targetExam: String,
        dailyWordGoal: Int,
        bio: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val uid = requireUid() ?: return@withContext Result.success(Unit)
        val path = "users/$uid"
        try {
            val updates = linkedMapOf<String, Any>(
                "displayName" to displayName,
                "targetExam" to targetExam,
                "dailyWordGoal" to dailyWordGoal,
                "bio" to bio,
                "lastActiveAt" to System.currentTimeMillis(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            firestore.collection("users").document(uid).update(updates).await()
            Result.success(Unit)
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.UPDATE, path, auth)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------------------
    // Admin Cloud Directory & Global Config
    // -------------------------------------------------------------------------

    suspend fun fetchAllUsersForAdmin(): Result<List<ManagedUserRecord>> = withContext(Dispatchers.IO) {
        if (!isVerifiedPrimaryAdmin(auth.currentUser)) {
            return@withContext Result.failure(Exception("Verify $PRIMARY_ADMIN_EMAIL to access cloud user directory."))
        }
        val path = "users"
        try {
            val snapshot = firestore.collection("users")
                .orderBy("lastActiveAt", Query.Direction.DESCENDING)
                .get()
                .await()
            val list = snapshot.documents.mapNotNull { doc ->
                val email = doc.getString("email")?.takeIf { it.isNotBlank() }
                val phone = doc.getString("phoneNumber") ?: ""
                val isPrimary = isAdminEmail(email)
                ManagedUserRecord(
                    id = doc.id,
                    displayName = doc.getString("displayName")?.ifBlank { "Learner" } ?: "Learner",
                    email = email,
                    phoneNumber = phone,
                    authMethod = doc.getString("authMethod") ?: "email",
                    isAdmin = isPrimary || (doc.getBoolean("isAdmin") ?: false),
                    isSuspended = if (isPrimary) false else (doc.getBoolean("isSuspended") ?: false),
                    dailyWordGoal = (doc.getLong("dailyWordGoal") ?: 20L).toInt(),
                    targetExam = doc.getString("targetExam") ?: "GRE / IELTS",
                    lastActiveAt = doc.getLong("lastActiveAt")
                        ?: doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            ?.toDate()?.time
                        ?: System.currentTimeMillis()
                )
            }
            Result.success(list)
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.LIST, path, auth)
            Result.failure(e)
        }
    }

    suspend fun adminUpsertUser(record: ManagedUserRecord): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isVerifiedPrimaryAdmin(auth.currentUser)) {
            return@withContext Result.failure(Exception("Email verification required for cloud admin edits."))
        }
        val path = "users/${record.id}"
        try {
            val isPrimary = isAdminEmail(record.email)
            val payload = linkedMapOf<String, Any>(
                "uid" to record.id,
                "displayName" to record.displayName,
                "authMethod" to record.authMethod,
                "isAdmin" to (isPrimary || record.isAdmin),
                "role" to if (isPrimary || record.isAdmin) "admin" else "user",
                "isSuspended" to if (isPrimary) false else record.isSuspended,
                "dailyWordGoal" to record.dailyWordGoal,
                "targetExam" to record.targetExam,
                "lastActiveAt" to record.lastActiveAt,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            record.email?.takeIf { it.isNotBlank() }?.let { payload["email"] = it }
            record.phoneNumber.takeIf { it.isNotBlank() }?.let { payload["phoneNumber"] = it }

            firestore.collection("users").document(record.id)
                .set(payload, SetOptions.merge())
                .await()
            Result.success(Unit)
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.WRITE, path, auth)
            Result.failure(e)
        }
    }

    suspend fun adminDeleteUser(userId: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isVerifiedPrimaryAdmin(auth.currentUser)) {
            return@withContext Result.failure(Exception("Email verification required for cloud admin delete."))
        }
        val path = "users/$userId"
        try {
            firestore.collection("users").document(userId).delete().await()
            Result.success(Unit)
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.DELETE, path, auth)
            Result.failure(e)
        }
    }

    suspend fun fetchGlobalAppConfig(): Result<GlobalAppConfig?> = withContext(Dispatchers.IO) {
        requireUid() ?: return@withContext Result.success(null)
        val path = "appConfig/global"
        try {
            val snap = firestore.collection("appConfig").document("global").get().await()
            if (!snap.exists()) return@withContext Result.success(null)
            Result.success(
                GlobalAppConfig(
                    defaultDailyWordGoal = (snap.getLong("defaultDailyWordGoal") ?: 20L).toInt(),
                    defaultFlipAnimation = snap.getBoolean("defaultFlipAnimation") ?: true,
                    defaultHaptic = snap.getBoolean("defaultHaptic") ?: true,
                    maintenanceNotice = snap.getString("maintenanceNotice") ?: "",
                    updatedAtMs = snap.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        ?.toDate()?.time ?: 0L
                )
            )
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.GET, path, auth)
            Result.failure(e)
        }
    }

    suspend fun saveGlobalAppConfig(config: GlobalAppConfig): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isVerifiedPrimaryAdmin(auth.currentUser)) {
            return@withContext Result.failure(Exception("Verified admin account required."))
        }
        val path = "appConfig/global"
        try {
            val payload = linkedMapOf<String, Any>(
                "defaultDailyWordGoal" to config.defaultDailyWordGoal,
                "defaultFlipAnimation" to config.defaultFlipAnimation,
                "defaultHaptic" to config.defaultHaptic,
                "maintenanceNotice" to config.maintenanceNotice,
                "updatedBy" to (auth.currentUser?.uid ?: ""),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            firestore.collection("appConfig").document("global")
                .set(payload, SetOptions.merge())
                .await()
            Result.success(Unit)
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.WRITE, path, auth)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------------------
    // Remote Catalogs & Exam Controls (Managed from Web Admin Console)
    // -------------------------------------------------------------------------

    fun observeContentCatalog(): Flow<Result<List<RemoteCatalogItem>>> = callbackFlow {
        if (requireUid() == null) {
            trySend(Result.success(emptyList()))
            close()
            return@callbackFlow
        }
        val listener = firestore.collection("contentCatalog")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    FirestoreErrorHandler.handleFirestoreError(error, OperationType.LIST, "contentCatalog", auth)
                    trySend(Result.failure(error))
                    return@addSnapshotListener
                }
                val items = snapshot?.documents?.mapNotNull { doc ->
                    val data = doc.data ?: return@mapNotNull null
                    AdminCatalogParser.parseCatalogItem(doc.id, data)
                }.orEmpty()
                trySend(Result.success(items))
            }
        awaitClose { listener.remove() }
    }

    fun observeExamCourseCatalog(): Flow<Result<List<RemoteExamCourseItem>>> = callbackFlow {
        if (requireUid() == null) {
            trySend(Result.success(emptyList()))
            close()
            return@callbackFlow
        }
        val listener = firestore.collection("examCourseCatalog")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    FirestoreErrorHandler.handleFirestoreError(error, OperationType.LIST, "examCourseCatalog", auth)
                    trySend(Result.failure(error))
                    return@addSnapshotListener
                }
                val items = snapshot?.documents?.mapNotNull { doc ->
                    val data = doc.data ?: return@mapNotNull null
                    AdminCatalogParser.parseExamCourseItem(doc.id, data)
                }.orEmpty()
                trySend(Result.success(items))
            }
        awaitClose { listener.remove() }
    }

    fun observeExamControls(): Flow<Result<List<RemoteExamControlItem>>> = callbackFlow {
        if (requireUid() == null) {
            trySend(Result.success(emptyList()))
            close()
            return@callbackFlow
        }
        val listener = firestore.collection("examControls")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    FirestoreErrorHandler.handleFirestoreError(error, OperationType.LIST, "examControls", auth)
                    trySend(Result.failure(error))
                    return@addSnapshotListener
                }
                val items = snapshot?.documents?.mapNotNull { doc ->
                    val data = doc.data ?: return@mapNotNull null
                    AdminCatalogParser.parseExamControlItem(doc.id, data)
                }.orEmpty()
                trySend(Result.success(items))
            }
        awaitClose { listener.remove() }
    }

    // -------------------------------------------------------------------------
    // Incremental Per-User Cloud Sync (Hybrid Room <-> Firestore)
    // -------------------------------------------------------------------------

    suspend fun syncProgressSummary(progress: UserProgressEntity): Result<Unit> = withContext(Dispatchers.IO) {
        val uid = requireUid() ?: return@withContext Result.success(Unit)
        val path = "users/$uid/sync/progress"
        try {
            val payload = linkedMapOf<String, Any>(
                "userId" to uid,
                "totalWords" to progress.totalWords,
                "knowCount" to progress.knowCount,
                "confusionCount" to progress.confusionCount,
                "dontKnowCount" to progress.dontKnowCount,
                "unratedCount" to progress.unratedCount,
                "streakDays" to progress.streakDays,
                "quizCompleted" to progress.quizCompleted,
                "quizTotalScore" to progress.quizTotalScore,
                "lastBackupTimestamp" to progress.lastBackupTimestamp,
                "lastCloudSyncTimestamp" to System.currentTimeMillis(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            firestore.collection("users").document(uid)
                .collection("sync").document("progress")
                .set(payload, SetOptions.merge())
                .await()
            Result.success(Unit)
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.WRITE, path, auth)
            Result.failure(e)
        }
    }

    suspend fun syncSingleWord(word: VocabularyWordEntity): Result<Unit> = withContext(Dispatchers.IO) {
        val uid = requireUid() ?: return@withContext Result.success(Unit)
        val docId = sanitizeDocId(word.id)
        val path = "users/$uid/words/$docId"
        try {
            firestore.collection("users").document(uid)
                .collection("words").document(docId)
                .set(wordToMap(word, uid), SetOptions.merge())
                .await()
            Result.success(Unit)
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.WRITE, path, auth)
            Result.failure(e)
        }
    }

    suspend fun deleteRemoteWords(wordIds: List<String>): Result<Unit> = withContext(Dispatchers.IO) {
        val uid = requireUid() ?: return@withContext Result.success(Unit)
        if (wordIds.isEmpty()) return@withContext Result.success(Unit)
        val path = "users/$uid/words"
        try {
            wordIds.chunked(BATCH_LIMIT).forEach { chunk ->
                val batch = firestore.batch()
                chunk.forEach { rawId ->
                    val ref = firestore.collection("users").document(uid)
                        .collection("words").document(sanitizeDocId(rawId))
                    batch.delete(ref)
                }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.DELETE, path, auth)
            Result.failure(e)
        }
    }

    suspend fun syncSingleCourse(course: CourseEntity): Result<Unit> = withContext(Dispatchers.IO) {
        val uid = requireUid() ?: return@withContext Result.success(Unit)
        val docId = sanitizeDocId(course.id)
        val path = "users/$uid/courses/$docId"
        try {
            firestore.collection("users").document(uid)
                .collection("courses").document(docId)
                .set(courseToMap(course, uid), SetOptions.merge())
                .await()
            Result.success(Unit)
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.WRITE, path, auth)
            Result.failure(e)
        }
    }

    suspend fun deleteRemoteCourse(courseId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val uid = requireUid() ?: return@withContext Result.success(Unit)
        val docId = sanitizeDocId(courseId)
        val path = "users/$uid/courses/$docId"
        try {
            firestore.collection("users").document(uid)
                .collection("courses").document(docId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.DELETE, path, auth)
            Result.failure(e)
        }
    }

    suspend fun syncSingleQuestionProgress(question: QuestionBankEntity): Result<Unit> = withContext(Dispatchers.IO) {
        val uid = requireUid() ?: return@withContext Result.success(Unit)
        val docId = sanitizeDocId(question.id)
        val path = "users/$uid/qbProgress/$docId"
        try {
            firestore.collection("users").document(uid)
                .collection("qbProgress").document(docId)
                .set(qbProgressToMap(question, uid), SetOptions.merge())
                .await()
            Result.success(Unit)
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.WRITE, path, auth)
            Result.failure(e)
        }
    }

    suspend fun syncSingleArticle(article: ArticleEntity): Result<Unit> = withContext(Dispatchers.IO) {
        val uid = requireUid() ?: return@withContext Result.success(Unit)
        val docId = sanitizeDocId(article.id)
        val path = "users/$uid/articles/$docId"
        try {
            firestore.collection("users").document(uid)
                .collection("articles").document(docId)
                .set(articleToMap(article, uid), SetOptions.merge())
                .await()
            Result.success(Unit)
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.WRITE, path, auth)
            Result.failure(e)
        }
    }

    suspend fun deleteRemoteArticle(articleId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val uid = requireUid() ?: return@withContext Result.success(Unit)
        val docId = sanitizeDocId(articleId)
        val path = "users/$uid/articles/$docId"
        try {
            firestore.collection("users").document(uid)
                .collection("articles").document(docId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.DELETE, path, auth)
            Result.failure(e)
        }
    }

    suspend fun syncBookReadingProgress(bookId: String, title: String, lastReadPage: Int, totalPages: Int): Result<Unit> =
        withContext(Dispatchers.IO) {
            val uid = requireUid() ?: return@withContext Result.success(Unit)
            val docId = sanitizeDocId(bookId)
            val path = "users/$uid/books/$docId"
            try {
                val payload = linkedMapOf<String, Any>(
                    "id" to bookId,
                    "userId" to uid,
                    "title" to title,
                    "lastReadPage" to lastReadPage,
                    "totalPages" to totalPages,
                    "lastOpenedAt" to System.currentTimeMillis(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                firestore.collection("users").document(uid)
                    .collection("books").document(docId)
                    .set(payload, SetOptions.merge())
                    .await()
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                FirestoreErrorHandler.handleFirestoreError(e, OperationType.WRITE, path, auth)
                Result.failure(e)
            }
        }

    // -------------------------------------------------------------------------
    // Exam Course Enrollment, Marksheet Attempts & Running Leaderboards
    // -------------------------------------------------------------------------

    suspend fun syncExamEnrollment(course: ExamCourseEntity): Result<Unit> = withContext(Dispatchers.IO) {
        val uid = requireUid() ?: return@withContext Result.success(Unit)
        val docId = sanitizeDocId(course.id)
        val path = "users/$uid/examEnrollments/$docId"
        try {
            val payload = linkedMapOf<String, Any>(
                "id" to course.id,
                "userId" to uid,
                "title" to course.title,
                "isEnrolled" to course.isEnrolled,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            firestore.collection("users").document(uid)
                .collection("examEnrollments").document(docId)
                .set(payload, SetOptions.merge())
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.WRITE, path, auth)
            Result.failure(e)
        }
    }

    suspend fun syncExamAttemptAndLeaderboard(
        exam: ExamEntity,
        attempt: ExamAttemptEntity,
        participantName: String,
        courseAttemptsForUser: List<ExamAttemptEntity>
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val uid = requireUid() ?: return@withContext Result.success(Unit)
        val safeName = participantName.trim().ifBlank {
            auth.currentUser?.displayName?.takeIf { it.isNotBlank() }
                ?: auth.currentUser?.email?.substringBefore("@")?.takeIf { it.isNotBlank() }
                ?: "Learner"
        }.take(120)

        val attemptDocId = sanitizeDocId(attempt.id)
        val attemptPath = "users/$uid/examAttempts/$attemptDocId"
        try {
            // 1. Always sync personal marksheet / answer script under user's private collection
            val attemptPayload = linkedMapOf<String, Any>(
                "id" to attempt.id,
                "userId" to uid,
                "examId" to attempt.examId,
                "examCourseId" to exam.courseId,
                "examTitle" to attempt.examTitle,
                "attemptedAt" to attempt.attemptedAt,
                "totalQuestions" to attempt.totalQuestions,
                "answeredCount" to attempt.answeredCount,
                "correctCount" to attempt.correctCount,
                "wrongCount" to attempt.wrongCount,
                "skippedCount" to attempt.skippedCount,
                "obtainedMarks" to attempt.obtainedMarks,
                "totalMarks" to attempt.totalMarks,
                "passed" to attempt.passed,
                "durationSecondsUsed" to attempt.durationSecondsUsed,
                "answersJson" to attempt.answersJson,
                "isRunningAttempt" to attempt.isRunningAttempt,
                "participantName" to safeName,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            firestore.collection("users").document(uid)
                .collection("examAttempts").document(attemptDocId)
                .set(attemptPayload, SetOptions.merge())
                .await()

            // 2. If taken as a Running exam attempt, publish to exam leaderboard (1st Running attempt stands)
            if (attempt.isRunningAttempt) {
                val cleanExamId = sanitizeDocId(exam.id)
                val entryRef = firestore.collection("examLeaderboards").document(cleanExamId)
                    .collection("entries").document(uid)
                val existingSnap = entryRef.get().await()
                if (!existingSnap.exists()) {
                    val lbPayload = linkedMapOf<String, Any>(
                        "userId" to uid,
                        "examId" to cleanExamId,
                        "rawExamId" to exam.id,
                        "examCourseId" to exam.courseId,
                        "participantName" to safeName,
                        "obtainedMarks" to attempt.obtainedMarks,
                        "totalMarks" to attempt.totalMarks,
                        "correctCount" to attempt.correctCount,
                        "wrongCount" to attempt.wrongCount,
                        "skippedCount" to attempt.skippedCount,
                        "durationSecondsUsed" to attempt.durationSecondsUsed,
                        "passed" to attempt.passed,
                        "attemptedAt" to attempt.attemptedAt,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    entryRef.set(lbPayload, SetOptions.merge()).await()
                }
            }

            // 3. Update Course-level Leaderboard entry using best attempt per exam in this course
            val cleanCourseId = sanitizeDocId(exam.courseId)
            val courseEntryRef = firestore.collection("examCourseLeaderboards").document(cleanCourseId)
                .collection("entries").document(uid)
            val combinedAttempts = (courseAttemptsForUser + attempt).distinctBy { it.id }
            val bestPerExam = combinedAttempts
                .groupBy { it.examId }
                .values
                .mapNotNull { list ->
                    list.filter { it.isRunningAttempt }.minByOrNull { it.attemptedAt }
                        ?: list.maxByOrNull { it.obtainedMarks }
                }
            if (bestPerExam.isNotEmpty()) {
                val totalObtained = bestPerExam.sumOf { it.obtainedMarks }
                val totalPossible = bestPerExam.sumOf { it.totalMarks }
                val totalAnswered = bestPerExam.sumOf { it.answeredCount }
                val totalCorrect = bestPerExam.sumOf { it.correctCount }
                val totalTime = bestPerExam.sumOf { it.durationSecondsUsed }
                val avgAccuracy = if (totalAnswered > 0) (totalCorrect * 100 / totalAnswered) else 0
                val coursePayload = linkedMapOf<String, Any>(
                    "userId" to uid,
                    "courseId" to cleanCourseId,
                    "rawCourseId" to exam.courseId,
                    "participantName" to safeName,
                    "totalObtainedMarks" to totalObtained,
                    "totalPossibleMarks" to totalPossible,
                    "examsParticipated" to bestPerExam.size,
                    "avgAccuracyPercent" to avgAccuracy,
                    "totalDurationSeconds" to totalTime,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                courseEntryRef.set(coursePayload, SetOptions.merge()).await()
            }

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.WRITE, attemptPath, auth)
            Result.failure(e)
        }
    }

    suspend fun fetchExamLeaderboard(examId: String): Result<List<ExamLeaderboardEntry>> = withContext(Dispatchers.IO) {
        val uid = requireUid() ?: return@withContext Result.success(emptyList())
        val cleanExamId = sanitizeDocId(examId)
        val path = "examLeaderboards/$cleanExamId/entries"
        try {
            val snap = firestore.collection("examLeaderboards")
                .document(cleanExamId)
                .collection("entries")
                .get()
                .await()

            val entries = snap.documents.mapNotNull { doc ->
                val userId = doc.getString("userId") ?: doc.id
                val name = doc.getString("participantName")?.takeIf { it.isNotBlank() } ?: "Learner"
                ExamLeaderboardEntry(
                    userId = userId,
                    examId = doc.getString("rawExamId") ?: examId,
                    examCourseId = doc.getString("examCourseId") ?: "",
                    participantName = name,
                    obtainedMarks = (doc.get("obtainedMarks") as? Number)?.toDouble() ?: 0.0,
                    totalMarks = (doc.get("totalMarks") as? Number)?.toDouble() ?: 0.0,
                    correctCount = (doc.get("correctCount") as? Number)?.toInt() ?: 0,
                    wrongCount = (doc.get("wrongCount") as? Number)?.toInt() ?: 0,
                    skippedCount = (doc.get("skippedCount") as? Number)?.toInt() ?: 0,
                    durationSecondsUsed = (doc.get("durationSecondsUsed") as? Number)?.toInt() ?: 0,
                    passed = doc.getBoolean("passed") ?: false,
                    attemptedAt = (doc.get("attemptedAt") as? Number)?.toLong() ?: 0L,
                    isCurrentUser = userId == uid
                )
            }.sortedWith(
                compareByDescending<ExamLeaderboardEntry> { it.obtainedMarks }
                    .thenBy { it.durationSecondsUsed }
                    .thenByDescending { it.correctCount }
            )
            Result.success(entries)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.LIST, path, auth)
            Result.failure(e)
        }
    }

    suspend fun fetchCourseLeaderboard(courseId: String): Result<List<ExamCourseLeaderboardEntry>> = withContext(Dispatchers.IO) {
        val uid = requireUid() ?: return@withContext Result.success(emptyList())
        val cleanCourseId = sanitizeDocId(courseId)
        val path = "examCourseLeaderboards/$cleanCourseId/entries"
        try {
            val snap = firestore.collection("examCourseLeaderboards")
                .document(cleanCourseId)
                .collection("entries")
                .get()
                .await()

            val sorted = snap.documents.mapNotNull { doc ->
                val userId = doc.getString("userId") ?: doc.id
                val name = doc.getString("participantName")?.takeIf { it.isNotBlank() } ?: "Learner"
                ExamCourseLeaderboardEntry(
                    rank = 0,
                    userId = userId,
                    participantName = name,
                    totalObtainedMarks = (doc.get("totalObtainedMarks") as? Number)?.toDouble() ?: 0.0,
                    totalPossibleMarks = (doc.get("totalPossibleMarks") as? Number)?.toDouble() ?: 0.0,
                    examsParticipated = (doc.get("examsParticipated") as? Number)?.toInt() ?: 0,
                    avgAccuracyPercent = (doc.get("avgAccuracyPercent") as? Number)?.toInt() ?: 0,
                    totalDurationSeconds = (doc.get("totalDurationSeconds") as? Number)?.toInt() ?: 0,
                    isCurrentUser = userId == uid
                )
            }.sortedWith(
                compareByDescending<ExamCourseLeaderboardEntry> { it.totalObtainedMarks }
                    .thenByDescending { it.avgAccuracyPercent }
                    .thenBy { it.totalDurationSeconds }
            ).mapIndexed { idx, item -> item.copy(rank = idx + 1) }

            Result.success(sorted)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.LIST, path, auth)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------------------
    // Full Bidirectional Hybrid Sync (Room <-> Firestore)
    // -------------------------------------------------------------------------

    suspend fun performFullHybridSync(database: AppDatabase): Result<HybridSyncResult> = withContext(Dispatchers.IO) {
        val uid = requireUid() ?: return@withContext Result.failure(Exception("Sign in to sync with cloud."))
        val userDoc = firestore.collection("users").document(uid)

        try {
            var pulledCourses = 0
            var pulledWords = 0
            var pulledQb = 0
            var pulledArticles = 0
            var pushedCount = 0

            // 1. Pull & Merge Courses
            val localCourses = database.courseDao().getAllCoursesList().associateBy { it.id }.toMutableMap()
            val remoteCoursesSnap = userDoc.collection("courses").get().await()
            val coursesToInsert = mutableListOf<CourseEntity>()
            remoteCoursesSnap.documents.forEach { doc ->
                val id = doc.getString("id")?.ifBlank { doc.id } ?: doc.id
                val title = doc.getString("title") ?: return@forEach
                val remoteCourse = CourseEntity(
                    id = id,
                    title = title,
                    description = doc.getString("description"),
                    createdAt = doc.getLong("createdAt") ?: System.currentTimeMillis(),
                    columnHeadersJson = doc.getString("columnHeadersJson")
                )
                if (!localCourses.containsKey(id)) {
                    coursesToInsert.add(remoteCourse)
                    localCourses[id] = remoteCourse
                    pulledCourses++
                }
            }
            if (coursesToInsert.isNotEmpty()) {
                database.courseDao().insertCourses(coursesToInsert)
            }

            // 2. Pull & Merge Words (preserving whichever side has newer/non-unrated progress)
            val localWordsList = database.vocabularyDao().getAllWordsList()
            val localWordsMap = localWordsList.associateBy { it.id }.toMutableMap()
            val remoteWordsSnap = userDoc.collection("words").get().await()
            val wordsToSaveLocally = mutableListOf<VocabularyWordEntity>()

            remoteWordsSnap.documents.forEach { doc ->
                val id = doc.getString("id")?.ifBlank { doc.id } ?: doc.id
                val wordText = doc.getString("word") ?: return@forEach
                val meaningText = doc.getString("meaning") ?: ""
                val remoteStatus = doc.getString("status") ?: "unrated"
                val remoteReviewed = (doc.getLong("timesReviewed") ?: 0L).toInt()
                val remoteReviewedAt = doc.getLong("lastReviewedAt") ?: 0L
                val remoteCorrect = (doc.getLong("quizCorrectCount") ?: 0L).toInt()
                val remoteIncorrect = (doc.getLong("quizIncorrectCount") ?: 0L).toInt()
                val remoteLastQuiz = doc.getString("lastQuizStatus") ?: "not_studied"
                val remoteReported = doc.getBoolean("isReported") ?: false
                val remoteReason = doc.getString("reportReason")

                val local = localWordsMap[id]
                if (local == null) {
                    val inserted = VocabularyWordEntity(
                        id = id,
                        word = wordText,
                        meaning = meaningText,
                        group = doc.getString("group") ?: "1",
                        synonyms = doc.getString("synonyms"),
                        extraWord = doc.getString("extraWord"),
                        extraMeaning = doc.getString("extraMeaning"),
                        example = doc.getString("example"),
                        mnemonic = doc.getString("mnemonic"),
                        status = remoteStatus,
                        customPlacesJson = doc.getString("customPlacesJson"),
                        courseId = doc.getString("courseId") ?: "course_default",
                        timesReviewed = remoteReviewed,
                        lastReviewedAt = remoteReviewedAt,
                        isReported = remoteReported,
                        reportReason = remoteReason,
                        lastQuizStatus = remoteLastQuiz,
                        quizCorrectCount = remoteCorrect,
                        quizIncorrectCount = remoteIncorrect
                    )
                    wordsToSaveLocally.add(inserted)
                    localWordsMap[id] = inserted
                    pulledWords++
                } else {
                    val useRemoteProgress = shouldPreferRemoteWordProgress(local, remoteStatus, remoteReviewed, remoteReviewedAt)
                    if (useRemoteProgress || remoteCorrect > local.quizCorrectCount || remoteIncorrect > local.quizIncorrectCount) {
                        val merged = local.copy(
                            status = if (useRemoteProgress) remoteStatus else local.status,
                            timesReviewed = maxOf(local.timesReviewed, remoteReviewed),
                            lastReviewedAt = maxOf(local.lastReviewedAt, remoteReviewedAt),
                            isReported = local.isReported || remoteReported,
                            reportReason = local.reportReason ?: remoteReason,
                            lastQuizStatus = if (remoteCorrect + remoteIncorrect > local.quizCorrectCount + local.quizIncorrectCount) remoteLastQuiz else local.lastQuizStatus,
                            quizCorrectCount = maxOf(local.quizCorrectCount, remoteCorrect),
                            quizIncorrectCount = maxOf(local.quizIncorrectCount, remoteIncorrect)
                        )
                        if (merged != local) {
                            wordsToSaveLocally.add(merged)
                            localWordsMap[id] = merged
                            pulledWords++
                        }
                    }
                }
            }
            if (wordsToSaveLocally.isNotEmpty()) {
                database.vocabularyDao().insertWords(wordsToSaveLocally)
            }

            // 3. Pull & Merge Question Bank Progress
            val localQuestions = database.questionBankDao().getAllQuestionsList().associateBy { it.id }
            val remoteQbSnap = userDoc.collection("qbProgress").get().await()
            remoteQbSnap.documents.forEach { doc ->
                val qId = doc.getString("id")?.ifBlank { doc.id } ?: doc.id
                val localQ = localQuestions[qId] ?: return@forEach
                val remoteStatus = doc.getString("status") ?: "unrated"
                val remoteTimes = (doc.getLong("timesAnswered") ?: 0L).toInt()
                val remoteAt = doc.getLong("lastAnsweredAt") ?: 0L
                val preferRemote = (localQ.status == "unrated" && remoteStatus != "unrated") ||
                    (remoteTimes > localQ.timesAnswered) ||
                    (remoteAt > localQ.lastAnsweredAt && remoteStatus != "unrated")
                if (preferRemote) {
                    database.questionBankDao().updateQuestionProgress(
                        id = localQ.id,
                        status = if (remoteStatus != "unrated") remoteStatus else localQ.status,
                        timesAnswered = maxOf(localQ.timesAnswered, remoteTimes),
                        lastAnsweredAt = maxOf(localQ.lastAnsweredAt, remoteAt)
                    )
                    pulledQb++
                }
            }

            // 4. Pull & Merge Saved Articles
            val localArticles = database.articleDao().getAllArticlesList().associateBy { it.id }
            val deletedTitles = database.deletedArticleDao().getAllDeletedNormalizedTitles().toSet()
            val remoteArticlesSnap = userDoc.collection("articles").get().await()
            val articlesToInsert = mutableListOf<ArticleEntity>()
            remoteArticlesSnap.documents.forEach { doc ->
                val id = doc.getString("id")?.ifBlank { doc.id } ?: doc.id
                val title = doc.getString("title") ?: return@forEach
                val content = doc.getString("content") ?: ""
                if (title.trim().lowercase() in deletedTitles) return@forEach
                if (!localArticles.containsKey(id)) {
                    articlesToInsert.add(
                        ArticleEntity(
                            id = id,
                            title = title,
                            content = content,
                            author = doc.getString("author") ?: "Unknown Author",
                            courseId = doc.getString("courseId") ?: "course_default",
                            createdAt = doc.getLong("createdAt") ?: System.currentTimeMillis(),
                            wordCount = (doc.getLong("wordCount") ?: 0L).toInt(),
                            sourceUrl = doc.getString("sourceUrl") ?: "",
                            websiteName = doc.getString("websiteName") ?: "",
                            publishedDate = doc.getString("publishedDate") ?: "",
                            faviconUrl = doc.getString("faviconUrl") ?: "",
                            coverImageUrl = doc.getString("coverImageUrl") ?: ""
                        )
                    )
                    pulledArticles++
                }
            }
            if (articlesToInsert.isNotEmpty()) {
                database.articleDao().insertArticles(articlesToInsert)
            }

            // 5. Pull & Merge Book Reading Progress
            val localBooks = database.bookDao().getAllBooksList().associateBy { it.id }
            val remoteBooksSnap = userDoc.collection("books").get().await()
            remoteBooksSnap.documents.forEach { doc ->
                val bId = doc.getString("id")?.ifBlank { doc.id } ?: doc.id
                val remotePage = (doc.getLong("lastReadPage") ?: 1L).toInt()
                val remoteOpenedAt = doc.getLong("lastOpenedAt") ?: 0L
                val localBook = localBooks[bId]
                if (localBook != null && remoteOpenedAt > localBook.lastOpenedAt && remotePage >= 1) {
                    database.bookDao().updateReadingProgress(bId, remotePage, remoteOpenedAt)
                }
            }

            // 6. Push local items to Firestore in chunked batches (max 400 writes per batch)
            val ops = mutableListOf<Pair<com.google.firebase.firestore.DocumentReference, Map<String, Any>>>()

            localCourses.values.forEach { course ->
                val docId = sanitizeDocId(course.id)
                ops.add(userDoc.collection("courses").document(docId) to courseToMap(course, uid))
            }

            // Push only words with actual user learning progress, flags, or quiz history
            // so a newly signed-in account never uploads untouched shared catalog words.
            val wordsToPush = localWordsMap.values.filter {
                it.status != "unrated" || it.timesReviewed > 0 || it.isReported ||
                    it.quizCorrectCount > 0 || it.quizIncorrectCount > 0
            }
            wordsToPush.forEach { word ->
                val docId = sanitizeDocId(word.id)
                ops.add(userDoc.collection("words").document(docId) to wordToMap(word, uid))
            }

            localQuestions.values
                .filter { it.status != "unrated" || it.timesAnswered > 0 }
                .forEach { q ->
                    val docId = sanitizeDocId(q.id)
                    ops.add(userDoc.collection("qbProgress").document(docId) to qbProgressToMap(q, uid))
                }

            val allArticlesAfter = database.articleDao().getAllArticlesList()
            allArticlesAfter.take(100).forEach { art ->
                // Guard against exceeding 1MB per document
                if (art.content.length <= 200_000) {
                    val docId = sanitizeDocId(art.id)
                    ops.add(userDoc.collection("articles").document(docId) to articleToMap(art, uid))
                }
            }

            localBooks.values
                .filter { it.lastReadPage > 1 || it.lastOpenedAt > 0L }
                .forEach { bk ->
                    val docId = sanitizeDocId(bk.id)
                    val map = linkedMapOf<String, Any>(
                        "id" to bk.id,
                        "userId" to uid,
                        "title" to bk.title,
                        "lastReadPage" to bk.lastReadPage,
                        "totalPages" to bk.totalPages,
                        "lastOpenedAt" to bk.lastOpenedAt,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    ops.add(userDoc.collection("books").document(docId) to map)
                }

            // 5b. Sync Exam Enrollments & Attempts per user cleanly
            try {
                val remoteEnrollSnap = userDoc.collection("examEnrollments").get().await()
                remoteEnrollSnap.documents.forEach { doc ->
                    val cId = doc.getString("id") ?: doc.id
                    val enrolled = doc.getBoolean("isEnrolled") ?: false
                    if (enrolled) {
                        database.examDao().setExamCourseEnrolled(cId, true)
                    }
                }
                database.examDao().getAllExamCoursesList()
                    .filter { it.isEnrolled }
                    .forEach { course ->
                        val docId = sanitizeDocId(course.id)
                        ops.add(
                            userDoc.collection("examEnrollments").document(docId) to linkedMapOf<String, Any>(
                                "id" to course.id,
                                "userId" to uid,
                                "title" to course.title,
                                "isEnrolled" to true,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    }

                val existingExamIds = database.examDao().getAllExamsList().map { it.id }.toSet()
                val localAttemptIds = database.examDao().getAllAttemptsList().map { it.id }.toSet()
                val remoteAttemptSnap = userDoc.collection("examAttempts").get().await()
                val attemptsToInsert = mutableListOf<ExamAttemptEntity>()
                remoteAttemptSnap.documents.forEach { doc ->
                    val attId = doc.getString("id") ?: doc.id
                    val examId = doc.getString("examId") ?: return@forEach
                    if (attId !in localAttemptIds && examId in existingExamIds) {
                        attemptsToInsert.add(
                            ExamAttemptEntity(
                                id = attId,
                                examId = examId,
                                examTitle = doc.getString("examTitle") ?: "",
                                attemptedAt = (doc.get("attemptedAt") as? Number)?.toLong() ?: System.currentTimeMillis(),
                                totalQuestions = (doc.get("totalQuestions") as? Number)?.toInt() ?: 0,
                                answeredCount = (doc.get("answeredCount") as? Number)?.toInt() ?: 0,
                                correctCount = (doc.get("correctCount") as? Number)?.toInt() ?: 0,
                                wrongCount = (doc.get("wrongCount") as? Number)?.toInt() ?: 0,
                                skippedCount = (doc.get("skippedCount") as? Number)?.toInt() ?: 0,
                                obtainedMarks = (doc.get("obtainedMarks") as? Number)?.toDouble() ?: 0.0,
                                totalMarks = (doc.get("totalMarks") as? Number)?.toDouble() ?: 0.0,
                                passed = doc.getBoolean("passed") ?: false,
                                durationSecondsUsed = (doc.get("durationSecondsUsed") as? Number)?.toInt() ?: 0,
                                examCourseId = doc.getString("examCourseId") ?: "",
                                answersJson = doc.getString("answersJson") ?: "{}",
                                isRunningAttempt = doc.getBoolean("isRunningAttempt") ?: true,
                                participantUid = uid,
                                participantName = doc.getString("participantName") ?: ""
                            )
                        )
                    }
                }
                if (attemptsToInsert.isNotEmpty()) {
                    database.examDao().insertAttempts(attemptsToInsert)
                }
            } catch (_: Exception) {
            }

            ops.chunked(BATCH_LIMIT).forEach { chunk ->
                val batch = firestore.batch()
                chunk.forEach { (ref, map) ->
                    batch.set(ref, map, SetOptions.merge())
                }
                batch.commit().await()
                pushedCount += chunk.size
            }

            // 7. Merge & Update UserProgressEntity strictly scoped to this authenticated uid
            val remoteProgressSnap = userDoc.collection("sync").document("progress").get().await()
            val localProgress = database.userProgressDao().getProgressOnce(uid)
            val finalWords = database.vocabularyDao().getAllWordsList()
            val now = System.currentTimeMillis()
            val remoteQuizCompleted = (remoteProgressSnap.getLong("quizCompleted") ?: 0L).toInt()
            val remoteQuizScore = (remoteProgressSnap.getLong("quizTotalScore") ?: 0L).toInt()
            val remoteStreak = (remoteProgressSnap.getLong("streakDays") ?: 1L).toInt()

            val mergedProgress = UserProgressEntity(
                userId = uid,
                totalWords = finalWords.size,
                knowCount = finalWords.count { it.status == "know" },
                confusionCount = finalWords.count { it.status == "confusion" },
                dontKnowCount = finalWords.count { it.status == "dont_know" },
                unratedCount = finalWords.count { it.status == "unrated" },
                streakDays = maxOf(localProgress?.streakDays ?: 1, remoteStreak),
                quizCompleted = maxOf(localProgress?.quizCompleted ?: 0, remoteQuizCompleted),
                quizTotalScore = maxOf(localProgress?.quizTotalScore ?: 0, remoteQuizScore),
                lastBackupTimestamp = localProgress?.lastBackupTimestamp ?: 0L,
                lastCloudSyncTimestamp = now
            )
            database.userProgressDao().insertOrUpdate(mergedProgress)
            syncProgressSummary(mergedProgress)

            Result.success(
                HybridSyncResult(
                    pulledCourses = pulledCourses,
                    pulledWords = pulledWords,
                    pulledQb = pulledQb,
                    pulledArticles = pulledArticles,
                    pushedCount = pushedCount,
                    syncedAt = now
                )
            )
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.WRITE, "users/$uid", auth)
            Log.e(TAG, "Full hybrid sync failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    private fun shouldPreferRemoteWordProgress(
        local: VocabularyWordEntity,
        remoteStatus: String,
        remoteReviewed: Int,
        remoteReviewedAt: Long
    ): Boolean {
        if (local.status == "unrated" && remoteStatus != "unrated") return true
        if (remoteStatus == "unrated" && local.status != "unrated") return false
        return remoteReviewed > local.timesReviewed || remoteReviewedAt > local.lastReviewedAt
    }

    private fun courseToMap(course: CourseEntity, uid: String): Map<String, Any> {
        val map = linkedMapOf<String, Any>(
            "id" to course.id,
            "userId" to uid,
            "title" to course.title,
            "createdAt" to course.createdAt,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        course.description?.let { map["description"] = it }
        course.columnHeadersJson?.let { map["columnHeadersJson"] = it }
        return map
    }

    private fun wordToMap(word: VocabularyWordEntity, uid: String): Map<String, Any> {
        val map = linkedMapOf<String, Any>(
            "id" to word.id,
            "userId" to uid,
            "word" to word.word,
            "meaning" to word.meaning,
            "group" to word.group,
            "status" to word.status,
            "courseId" to word.courseId,
            "timesReviewed" to word.timesReviewed,
            "lastReviewedAt" to word.lastReviewedAt,
            "isReported" to word.isReported,
            "quizCorrectCount" to word.quizCorrectCount,
            "quizIncorrectCount" to word.quizIncorrectCount,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        word.synonyms?.let { map["synonyms"] = it }
        word.extraWord?.let { map["extraWord"] = it }
        word.extraMeaning?.let { map["extraMeaning"] = it }
        word.example?.let { map["example"] = it }
        word.mnemonic?.let { map["mnemonic"] = it }
        word.customPlacesJson?.let { map["customPlacesJson"] = it }
        word.reportReason?.let { map["reportReason"] = it }
        word.lastQuizStatus?.let { map["lastQuizStatus"] = it }
        return map
    }

    private fun qbProgressToMap(q: QuestionBankEntity, uid: String): Map<String, Any> = linkedMapOf(
        "id" to q.id,
        "userId" to uid,
        "bankName" to q.bankName,
        "status" to q.status,
        "timesAnswered" to q.timesAnswered,
        "lastAnsweredAt" to q.lastAnsweredAt,
        "updatedAt" to FieldValue.serverTimestamp()
    )

    private fun articleToMap(art: ArticleEntity, uid: String): Map<String, Any> = linkedMapOf(
        "id" to art.id,
        "userId" to uid,
        "title" to art.title,
        "content" to art.content,
        "author" to art.author,
        "courseId" to art.courseId,
        "createdAt" to art.createdAt,
        "wordCount" to art.wordCount,
        "sourceUrl" to art.sourceUrl,
        "websiteName" to art.websiteName,
        "publishedDate" to art.publishedDate,
        "faviconUrl" to art.faviconUrl,
        "coverImageUrl" to art.coverImageUrl,
        "updatedAt" to FieldValue.serverTimestamp()
    )

    private fun sanitizeDocId(raw: String): String {
        val cleaned = raw.replace("/", "_").replace("..", "_").trim()
        return cleaned.ifBlank { "doc_${System.currentTimeMillis()}" }.take(140)
    }

    companion object {
        private const val TAG = "FirestoreSyncRepo"
        private const val PRIMARY_ADMIN_EMAIL = "mohammad.001ekram@gmail.com"
        private val ADMIN_EMAILS = setOf(
            "mohammad.001ekram@gmail.com",
            "ekram.bhuiyan110@gmail.com"
        )
        private const val BATCH_LIMIT = 400

        fun isAdminEmail(email: String?): Boolean {
            val normalized = email?.trim()?.lowercase() ?: return false
            return normalized in ADMIN_EMAILS
        }
    }
}
