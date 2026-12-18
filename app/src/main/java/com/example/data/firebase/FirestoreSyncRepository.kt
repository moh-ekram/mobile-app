package com.example.data.firebase

import android.content.Context
import android.util.Log
import com.example.R
import com.example.data.local.AppDatabase
import com.example.data.model.ArticleEntity
import com.example.data.model.CourseEntity
import com.example.data.model.ExamAttemptEntity
import com.example.data.model.ExamCodec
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
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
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

    private fun requireVerifiedEmailLower(): String? {
        val user = auth.currentUser ?: return null
        val email = user.email?.trim()?.lowercase(java.util.Locale.US)?.takeIf { it.isNotBlank() } ?: return null
        val isVerifiedOrGoogle = user.isEmailVerified || user.providerData.any { it.providerId == "google.com" }
        return if (isVerifiedOrGoogle) email else null
    }

    private fun hasAuthoritativeExamEnrollmentProvenance(data: Map<String, Any?>?): Boolean {
        if (data == null || data.isEmpty()) return false
        val hasPkgRef = !((data["enrolledViaPackageId"] as? String).isNullOrBlank()) ||
            !((data["packageId"] as? String).isNullOrBlank()) ||
            !((data["transactionId"] as? String).isNullOrBlank()) ||
            (data["grantedByAdmin"] as? Boolean == true)
        if (hasPkgRef) return true
        val source = (data["source"] as? String)?.trim()?.lowercase(java.util.Locale.US).orEmpty()
        return source in setOf("admin", "website", "package", "free_package")
    }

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

    private fun formatDocVersionToken(data: Map<String, Any?>?): String? {
        if (data.isNullOrEmpty()) return null
        return data.entries
            .sortedBy { it.key }
            .joinToString("|") { (k, v) ->
                val valStr = when (v) {
                    is com.google.firebase.Timestamp -> v.toDate().time.toString()
                    else -> v?.toString().orEmpty()
                }
                "$k=$valStr"
            }
            .takeIf { it.isNotBlank() }
    }

    private fun extractSourcesVersionString(data: Map<String, Any?>?): String? {
        if (data.isNullOrEmpty()) return null
        val explicit = data["catalogVersion"] ?: data["version"] ?: data["sourcesVersion"]
        if (explicit != null) {
            val formatted = when (explicit) {
                is com.google.firebase.Timestamp -> explicit.toDate().time.toString()
                else -> explicit.toString().trim()
            }
            if (formatted.isNotBlank()) return formatted
        }
        return formatDocVersionToken(data)
    }

    suspend fun fetchSourcesCatalogVersionOnce(): Result<String?> = withContext(Dispatchers.IO) {
        val path = "appConfig/sources"
        try {
            val snap = firestore.collection("appConfig").document("sources").get().await()
            if (!snap.exists()) return@withContext Result.success(null)
            Result.success(extractSourcesVersionString(snap.data))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.GET, path, auth)
            Result.failure(e)
        }
    }

    suspend fun fetchCatalogVersionToken(): Result<String?> = withContext(Dispatchers.IO) {
        val path = "appConfig/catalog"
        try {
            coroutineScope {
                val catalogDeferred = async {
                    firestore.collection("appConfig").document("catalog").get().await()
                }
                val sourcesDeferred = async {
                    runCatching {
                        firestore.collection("appConfig").document("sources").get().await()
                    }.getOrNull()
                }
                val catalogSnap = catalogDeferred.await()
                val sourcesSnap = sourcesDeferred.await()
                val catalogPart = if (catalogSnap.exists()) formatDocVersionToken(catalogSnap.data) else null
                val sourcesPart = if (sourcesSnap?.exists() == true) extractSourcesVersionString(sourcesSnap.data) else null
                val combined = listOfNotNull(
                    catalogPart?.let { "catalog:$it" },
                    sourcesPart?.let { "sources:$it" }
                ).joinToString("||").takeIf { it.isNotBlank() }
                Result.success(combined)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.GET, path, auth)
            Result.failure(e)
        }
    }

    suspend fun fetchContentCatalogOnce(): Result<List<RemoteCatalogItem>> = withContext(Dispatchers.IO) {
        try {
            val snapshot = firestore.collection("contentCatalog").get().await()
            val items = snapshot.documents.mapNotNull { doc ->
                val data = doc.data ?: return@mapNotNull null
                AdminCatalogParser.parseCatalogItem(doc.id, data)
            }
            Result.success(items)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.LIST, "contentCatalog", auth)
            Result.failure(e)
        }
    }

    suspend fun fetchExamCourseCatalogOnce(): Result<List<RemoteExamCourseItem>> = withContext(Dispatchers.IO) {
        try {
            val snapshot = firestore.collection("examCourseCatalog").get().await()
            val items = snapshot.documents.mapNotNull { doc ->
                val data = doc.data ?: return@mapNotNull null
                AdminCatalogParser.parseExamCourseItem(doc.id, data)
            }
            Result.success(items)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.LIST, "examCourseCatalog", auth)
            Result.failure(e)
        }
    }

    suspend fun fetchExamControlsOnce(): Result<List<RemoteExamControlItem>> = withContext(Dispatchers.IO) {
        try {
            val snapshot = firestore.collection("examControls").get().await()
            val items = snapshot.documents.mapNotNull { doc ->
                val data = doc.data ?: return@mapNotNull null
                AdminCatalogParser.parseExamControlItem(doc.id, data)
            }
            Result.success(items)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.LIST, "examControls", auth)
            Result.failure(e)
        }
    }

    suspend fun fetchPackageAdsOnce(): Result<List<RemotePackageAdItem>> = withContext(Dispatchers.IO) {
        try {
            val snapshot = firestore.collection("packages").get().await()
            val items = snapshot.documents.mapNotNull { doc ->
                val data = doc.data ?: return@mapNotNull null
                AdminCatalogParser.parsePackageAdItem(doc.id, data)
            }
            Result.success(items)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.LIST, "packages", auth)
            Result.failure(e)
        }
    }

    fun observeContentCatalog(): Flow<Result<List<RemoteCatalogItem>>> = callbackFlow {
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
    }.flowOn(Dispatchers.IO)

    fun observeExamCourseCatalog(): Flow<Result<List<RemoteExamCourseItem>>> = callbackFlow {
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
    }.flowOn(Dispatchers.IO)

    fun observeExamControls(): Flow<Result<List<RemoteExamControlItem>>> = callbackFlow {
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
    }.flowOn(Dispatchers.IO)

    fun observeSourcesCatalogVersion(): Flow<Result<String?>> = callbackFlow {
        val listener = firestore.collection("appConfig").document("sources")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    FirestoreErrorHandler.handleFirestoreError(error, OperationType.GET, "appConfig/sources", auth)
                    trySend(Result.failure(error))
                    return@addSnapshotListener
                }
                val ver = if (snapshot?.exists() == true) {
                    extractSourcesVersionString(snapshot.data)
                } else null
                trySend(Result.success(ver))
            }
        awaitClose { listener.remove() }
    }.flowOn(Dispatchers.IO)

    fun observePackageAds(): Flow<Result<List<RemotePackageAdItem>>> = callbackFlow {
        val listener = firestore.collection("packages")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    FirestoreErrorHandler.handleFirestoreError(error, OperationType.LIST, "packages", auth)
                    trySend(Result.failure(error))
                    return@addSnapshotListener
                }
                val items = snapshot?.documents?.mapNotNull { doc ->
                    val data = doc.data ?: return@mapNotNull null
                    AdminCatalogParser.parsePackageAdItem(doc.id, data)
                }.orEmpty()
                trySend(Result.success(items))
            }
        awaitClose { listener.remove() }
    }.flowOn(Dispatchers.IO)

    fun observePackageEntitlements(): Flow<Result<PackageEntitlements>> = callbackFlow {
        val uid = requireUid()
        if (uid == null) {
            trySend(Result.success(PackageEntitlements()))
            close()
            return@callbackFlow
        }
        val userDoc = firestore.collection("users").document(uid)
        val syncPath = "users/$uid/sync/packageEntitlements"
        var syncEntitlements = PackageEntitlements()
        var summaryEntitlements = PackageEntitlements()
        var hasSyncEmission = false
        var hasSummaryEmission = false

        fun emitMergedIfReady() {
            if (hasSyncEmission || hasSummaryEmission) {
                trySend(Result.success(syncEntitlements.mergeWith(summaryEntitlements)))
            }
        }

        val syncListener = userDoc.collection("sync").document("packageEntitlements")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    FirestoreErrorHandler.handleFirestoreError(error, OperationType.GET, syncPath, auth)
                    if (!hasSummaryEmission) {
                        trySend(Result.failure(error))
                    } else {
                        emitMergedIfReady()
                    }
                    return@addSnapshotListener
                }
                syncEntitlements = AdminCatalogParser.parsePackageEntitlements(snapshot?.data)
                hasSyncEmission = true
                emitMergedIfReady()
            }

        val summaryListener = userDoc.collection("packageEntitlements").document("summary")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    summaryEntitlements = PackageEntitlements()
                    hasSummaryEmission = true
                    emitMergedIfReady()
                    return@addSnapshotListener
                }
                summaryEntitlements = AdminCatalogParser.parsePackageEntitlements(snapshot?.data)
                hasSummaryEmission = true
                emitMergedIfReady()
            }

        awaitClose {
            syncListener.remove()
            summaryListener.remove()
        }
    }.flowOn(Dispatchers.IO)

    fun observeUserEnrolledPackages(): Flow<Result<PackageEntitlements>> = callbackFlow {
        val uid = requireUid()
        if (uid == null) {
            trySend(Result.success(PackageEntitlements()))
            close()
            return@callbackFlow
        }
        val listener = firestore.collection("users").document(uid)
            .collection("enrolledPackages")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    trySend(Result.success(PackageEntitlements()))
                    return@addSnapshotListener
                }
                var merged = PackageEntitlements()
                snapshot?.documents?.forEach { doc ->
                    val data = doc.data ?: emptyMap()
                    val isEnrolled = data["isEnrolled"] as? Boolean ?: true
                    val isActive = AdminCatalogParser.isDocActive(data)
                    if (isEnrolled && isActive) {
                        val pkgId = (data["packageId"] as? String)?.takeIf { it.isNotBlank() } ?: doc.id
                        merged = merged.mergeWith(parseEnrolledPackageDocToEntitlements(pkgId, data))
                    }
                }
                trySend(Result.success(merged))
            }
        awaitClose { listener.remove() }
    }.flowOn(Dispatchers.IO)

    fun observeEmailAndPackageEnrollments(): Flow<Result<PackageEntitlements>> = callbackFlow {
        val uid = requireUid()
        if (uid == null) {
            trySend(Result.success(PackageEntitlements()))
            close()
            return@callbackFlow
        }
        val rawEmailTrimmed = auth.currentUser?.email?.trim()?.takeIf { it.isNotBlank() }
        val emailLower = requireVerifiedEmailLower()
        var emailDocEnt = PackageEntitlements()
        var uidEnrollEnt = PackageEntitlements()
        var emailLowerEnrollEnt = PackageEntitlements()
        var emailEnrollEnt = PackageEntitlements()
        var rawEmailEnrollEnt = PackageEntitlements()

        fun emitAll() {
            val merged = emailDocEnt
                .mergeWith(uidEnrollEnt)
                .mergeWith(emailLowerEnrollEnt)
                .mergeWith(emailEnrollEnt)
                .mergeWith(rawEmailEnrollEnt)
            trySend(Result.success(merged))
        }

        val registrations = mutableListOf<com.google.firebase.firestore.ListenerRegistration>()

        if (!emailLower.isNullOrBlank()) {
            try {
                registrations.add(
                    firestore.collection("emailEntitlements").document(emailLower)
                        .addSnapshotListener { snapshot, error ->
                            if (error != null) {
                                emailDocEnt = PackageEntitlements()
                            } else {
                                emailDocEnt = AdminCatalogParser.parseApprovedPackageEnrollmentDoc(
                                    docId = emailLower,
                                    data = snapshot?.data
                                ) ?: PackageEntitlements()
                            }
                            emitAll()
                        }
                )
            } catch (_: Exception) {
            }

            try {
                registrations.add(
                    firestore.collection("packageEnrollments")
                        .whereEqualTo("userEmailLower", emailLower)
                        .addSnapshotListener { snapshot, error ->
                            if (error != null) {
                                emailLowerEnrollEnt = PackageEntitlements()
                            } else {
                                var merged = PackageEntitlements()
                                snapshot?.documents?.forEach { doc ->
                                    AdminCatalogParser.parseApprovedPackageEnrollmentDoc(doc.id, doc.data)?.let {
                                        merged = merged.mergeWith(it)
                                    }
                                }
                                emailLowerEnrollEnt = merged
                            }
                            emitAll()
                        }
                )
            } catch (_: Exception) {
            }

            try {
                registrations.add(
                    firestore.collection("packageEnrollments")
                        .whereEqualTo("userEmail", emailLower)
                        .addSnapshotListener { snapshot, error ->
                            if (error != null) {
                                emailEnrollEnt = PackageEntitlements()
                            } else {
                                var merged = PackageEntitlements()
                                snapshot?.documents?.forEach { doc ->
                                    AdminCatalogParser.parseApprovedPackageEnrollmentDoc(doc.id, doc.data)?.let {
                                        merged = merged.mergeWith(it)
                                    }
                                }
                                emailEnrollEnt = merged
                            }
                            emitAll()
                        }
                )
            } catch (_: Exception) {
            }

            if (rawEmailTrimmed != null && rawEmailTrimmed != emailLower) {
                try {
                    registrations.add(
                        firestore.collection("packageEnrollments")
                            .whereEqualTo("userEmail", rawEmailTrimmed)
                            .addSnapshotListener { snapshot, error ->
                                if (error != null) {
                                    rawEmailEnrollEnt = PackageEntitlements()
                                } else {
                                    var merged = PackageEntitlements()
                                    snapshot?.documents?.forEach { doc ->
                                        AdminCatalogParser.parseApprovedPackageEnrollmentDoc(doc.id, doc.data)?.let {
                                            merged = merged.mergeWith(it)
                                        }
                                    }
                                    rawEmailEnrollEnt = merged
                                }
                                emitAll()
                            }
                    )
                } catch (_: Exception) {
                }
            }
        }

        try {
            registrations.add(
                firestore.collection("packageEnrollments")
                    .whereEqualTo("userId", uid)
                    .addSnapshotListener { snapshot, error ->
                        if (error != null) {
                            uidEnrollEnt = PackageEntitlements()
                        } else {
                            var merged = PackageEntitlements()
                            snapshot?.documents?.forEach { doc ->
                                AdminCatalogParser.parseApprovedPackageEnrollmentDoc(doc.id, doc.data)?.let {
                                    merged = merged.mergeWith(it)
                                }
                            }
                            uidEnrollEnt = merged
                        }
                        emitAll()
                    }
            )
        } catch (_: Exception) {
        }

        awaitClose {
            registrations.forEach { it.remove() }
        }
    }.flowOn(Dispatchers.IO)

    fun observeUserExamEnrollments(): Flow<Result<Set<String>>> = callbackFlow<Result<Set<String>>> {
        val uid = requireUid()
        if (uid == null) {
            trySend(Result.success(emptySet()))
            close()
            return@callbackFlow
        }
        val path = "users/$uid/examEnrollments"
        val listener = firestore.collection("users").document(uid)
            .collection("examEnrollments")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    FirestoreErrorHandler.handleFirestoreError(error, OperationType.LIST, path, auth)
                    trySend(Result.failure(error))
                    return@addSnapshotListener
                }
                val ids = mutableSetOf<String>()
                snapshot?.documents?.forEach { doc ->
                    val data = doc.data
                    val enrolled = doc.getBoolean("isEnrolled") ?: false
                    if (enrolled && hasAuthoritativeExamEnrollmentProvenance(data)) {
                        doc.id.takeIf { it.isNotBlank() }?.let { ids.add(it) }
                        doc.getString("id")?.trim()?.takeIf { it.isNotBlank() }?.let { ids.add(it) }
                        doc.getString("courseId")?.trim()?.takeIf { it.isNotBlank() }?.let { ids.add(it) }
                        doc.getString("examCourseId")?.trim()?.takeIf { it.isNotBlank() }?.let { ids.add(it) }
                        doc.getString("excelCourseId")?.trim()?.takeIf { it.isNotBlank() }?.let { ids.add(it) }
                    }
                }
                trySend(Result.success(ids))
            }
        awaitClose { listener.remove() }
    }.flowOn(Dispatchers.IO)

    fun observeUserEnrolledCourses(): Flow<Result<PackageEntitlements>> = callbackFlow {
        val uid = requireUid()
        if (uid == null) {
            trySend(Result.success(PackageEntitlements()))
            close()
            return@callbackFlow
        }
        val path = "users/$uid/courses"
        val listener = firestore.collection("users").document(uid)
            .collection("courses")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    FirestoreErrorHandler.handleFirestoreError(error, OperationType.LIST, path, auth)
                    trySend(Result.failure(error))
                    return@addSnapshotListener
                }
                val courseIds = mutableSetOf<String>()
                val driveFileIds = mutableSetOf<String>()
                val courseKeys = mutableSetOf<String>()
                snapshot?.documents?.forEach { doc ->
                    if (doc.getBoolean("isEnrolled") == true) {
                        doc.id.takeIf { it.isNotBlank() }?.let { courseIds.add(it) }
                        doc.getString("id")?.trim()?.takeIf { it.isNotBlank() }?.let { courseIds.add(it) }
                        doc.getString("courseId")?.trim()?.takeIf { it.isNotBlank() }?.let { courseIds.add(it) }
                        (doc.getString("driveFileId") ?: doc.getString("fileId"))
                            ?.trim()?.takeIf { it.isNotBlank() }?.let { driveFileIds.add(it) }
                        val rawKey = doc.getString("courseKey")?.takeIf { it.isNotBlank() }
                            ?: doc.getString("title")?.takeIf { it.isNotBlank() }
                            ?: doc.getString("name")
                        AdminCatalogParser.normalizeCourseKey(rawKey)
                            .takeIf { it.isNotBlank() }
                            ?.let { courseKeys.add(it) }
                    }
                }
                trySend(
                    Result.success(
                        PackageEntitlements(
                            directEnrolledCourseIds = courseIds,
                            unlockedCourseKeys = courseKeys,
                            unlockedCourseDriveFileIds = driveFileIds
                        )
                    )
                )
            }
        awaitClose { listener.remove() }
    }.flowOn(Dispatchers.IO)

    suspend fun fetchPackageEntitlementsOnce(): Result<PackageEntitlements> = withContext(Dispatchers.IO) {
        val uid = requireUid() ?: return@withContext Result.success(PackageEntitlements())
        val userDoc = firestore.collection("users").document(uid)
        try {
            val entSnap = userDoc.collection("sync").document("packageEntitlements").get().await()
            var merged = AdminCatalogParser.parsePackageEntitlements(entSnap.data)

            try {
                val summarySnap = userDoc.collection("packageEntitlements").document("summary").get().await()
                if (summarySnap.exists()) {
                    merged = merged.mergeWith(AdminCatalogParser.parsePackageEntitlements(summarySnap.data))
                }
            } catch (_: Exception) {
            }

            try {
                val enrolledPkgSnap = userDoc.collection("enrolledPackages").get().await()
                enrolledPkgSnap.documents.forEach { doc ->
                    val data = doc.data ?: emptyMap()
                    val isEnrolled = data["isEnrolled"] as? Boolean ?: true
                    if (isEnrolled && AdminCatalogParser.isDocActive(data)) {
                        val pkgId = (data["packageId"] as? String)?.takeIf { it.isNotBlank() } ?: doc.id
                        merged = merged.mergeWith(parseEnrolledPackageDocToEntitlements(pkgId, data))
                    }
                }
            } catch (_: Exception) {
            }

            val directCourseIds = mutableSetOf<String>()
            val courseDriveFileIds = mutableSetOf<String>()
            val courseKeys = mutableSetOf<String>()
            try {
                val courseSnap = userDoc.collection("courses").get().await()
                courseSnap.documents.forEach { doc ->
                    if (doc.getBoolean("isEnrolled") == true) {
                        doc.id.takeIf { it.isNotBlank() }?.let { directCourseIds.add(it) }
                        doc.getString("id")?.trim()?.takeIf { it.isNotBlank() }?.let { directCourseIds.add(it) }
                        doc.getString("courseId")?.trim()?.takeIf { it.isNotBlank() }?.let { directCourseIds.add(it) }
                        (doc.getString("driveFileId") ?: doc.getString("fileId"))
                            ?.trim()?.takeIf { it.isNotBlank() }?.let { courseDriveFileIds.add(it) }
                        val rawKey = doc.getString("courseKey")?.takeIf { it.isNotBlank() }
                            ?: doc.getString("title")?.takeIf { it.isNotBlank() }
                            ?: doc.getString("name")
                        AdminCatalogParser.normalizeCourseKey(rawKey)
                            .takeIf { it.isNotBlank() }
                            ?.let { courseKeys.add(it) }
                    }
                }
            } catch (_: Exception) {
            }

            val directExamCourseIds = mutableSetOf<String>()
            try {
                val examSnap = userDoc.collection("examEnrollments").get().await()
                examSnap.documents.forEach { doc ->
                    val data = doc.data
                    if (doc.getBoolean("isEnrolled") == true && hasAuthoritativeExamEnrollmentProvenance(data)) {
                        doc.id.takeIf { it.isNotBlank() }?.let { directExamCourseIds.add(it) }
                        doc.getString("id")?.trim()?.takeIf { it.isNotBlank() }?.let { directExamCourseIds.add(it) }
                        doc.getString("courseId")?.trim()?.takeIf { it.isNotBlank() }?.let { directExamCourseIds.add(it) }
                        doc.getString("examCourseId")?.trim()?.takeIf { it.isNotBlank() }?.let { directExamCourseIds.add(it) }
                        doc.getString("excelCourseId")?.trim()?.takeIf { it.isNotBlank() }?.let { directExamCourseIds.add(it) }
                    }
                }
            } catch (_: Exception) {
            }

            val emailLower = requireVerifiedEmailLower()
            if (!emailLower.isNullOrBlank()) {
                try {
                    val emailSnap = firestore.collection("emailEntitlements").document(emailLower).get().await()
                    AdminCatalogParser.parseApprovedPackageEnrollmentDoc(emailLower, emailSnap.data)?.let {
                        merged = merged.mergeWith(it)
                    }
                } catch (_: Exception) {
                }
                try {
                    val pkgByEmailLower = firestore.collection("packageEnrollments")
                        .whereEqualTo("userEmailLower", emailLower)
                        .get().await()
                    pkgByEmailLower.documents.forEach { doc ->
                        AdminCatalogParser.parseApprovedPackageEnrollmentDoc(doc.id, doc.data)?.let {
                            merged = merged.mergeWith(it)
                        }
                    }
                } catch (_: Exception) {
                }
                try {
                    val pkgByEmail = firestore.collection("packageEnrollments")
                        .whereEqualTo("userEmail", emailLower)
                        .get().await()
                    pkgByEmail.documents.forEach { doc ->
                        AdminCatalogParser.parseApprovedPackageEnrollmentDoc(doc.id, doc.data)?.let {
                            merged = merged.mergeWith(it)
                        }
                    }
                } catch (_: Exception) {
                }
                val rawEmailTrimmed = auth.currentUser?.email?.trim()?.takeIf { it.isNotBlank() }
                if (rawEmailTrimmed != null && rawEmailTrimmed != emailLower) {
                    try {
                        val pkgByRawEmail = firestore.collection("packageEnrollments")
                            .whereEqualTo("userEmail", rawEmailTrimmed)
                            .get().await()
                        pkgByRawEmail.documents.forEach { doc ->
                            AdminCatalogParser.parseApprovedPackageEnrollmentDoc(doc.id, doc.data)?.let {
                                merged = merged.mergeWith(it)
                            }
                        }
                    } catch (_: Exception) {
                    }
                }
            }
            try {
                val pkgByUid = firestore.collection("packageEnrollments")
                    .whereEqualTo("userId", uid)
                    .get().await()
                pkgByUid.documents.forEach { doc ->
                    AdminCatalogParser.parseApprovedPackageEnrollmentDoc(doc.id, doc.data)?.let {
                        merged = merged.mergeWith(it)
                    }
                }
            } catch (_: Exception) {
            }

            Result.success(
                merged.mergeWith(
                    PackageEntitlements(
                        unlockedCourseKeys = courseKeys,
                        unlockedCourseDriveFileIds = courseDriveFileIds,
                        directEnrolledCourseIds = directCourseIds,
                        directEnrolledExamCourseIds = directExamCourseIds
                    )
                )
            )
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.GET, "users/$uid/sync/packageEntitlements", auth)
            Result.failure(e)
        }
    }

    private fun parseEnrolledPackageDocToEntitlements(
        pkgId: String,
        data: Map<String, Any?>
    ): PackageEntitlements {
        val base = AdminCatalogParser.parsePackageEntitlements(data)
        val bundleItems = AdminCatalogParser.extractBundleItems(data)
        val courseIds = base.unlockedCourseIds.toMutableSet()
        val courseKeys = base.unlockedCourseKeys.toMutableSet()
        val courseDriveIds = base.unlockedCourseDriveFileIds.toMutableSet()
        val qbIds = base.unlockedQbIds.toMutableSet()
        val qbDriveIds = base.unlockedQbDriveFileIds.toMutableSet()
        val examCourseIds = base.unlockedExamCourseIds.toMutableSet()
        val examIds = base.unlockedExamIds.toMutableSet()

        bundleItems.forEach { b ->
            val rawKey = b.courseKey.ifBlank { b.effectiveTitle }
            when (b.type) {
                "course" -> {
                    if (b.effectiveId.isNotBlank()) courseIds.add(b.effectiveId)
                    if (b.driveFileId.isNotBlank()) courseDriveIds.add(b.driveFileId)
                    AdminCatalogParser.normalizeCourseKey(rawKey).takeIf { it.isNotBlank() }?.let { courseKeys.add(it) }
                }
                "qb" -> {
                    if (b.effectiveId.isNotBlank()) qbIds.add(b.effectiveId)
                    if (b.driveFileId.isNotBlank()) qbDriveIds.add(b.driveFileId)
                }
                "exam_course" -> if (b.effectiveId.isNotBlank()) examCourseIds.add(b.effectiveId)
                "exam" -> if (b.effectiveId.isNotBlank()) examIds.add(b.effectiveId)
            }
        }
        return base.copy(
            activePackageIds = if (pkgId.isNotBlank()) base.activePackageIds + pkgId else base.activePackageIds,
            unlockedCourseIds = courseIds,
            unlockedCourseKeys = courseKeys,
            unlockedCourseDriveFileIds = courseDriveIds,
            unlockedQbIds = qbIds,
            unlockedQbDriveFileIds = qbDriveIds,
            unlockedExamCourseIds = examCourseIds,
            unlockedExamIds = examIds
        )
    }

    suspend fun activateFreePackageInFirestore(
        pkg: RemotePackageAdItem,
        catalogCourses: List<RemoteCatalogItem>,
        catalogQbFiles: List<RemoteCatalogItem>,
        catalogExamCourses: List<RemoteExamCourseItem>
    ): Result<PackageEntitlements> = withContext(Dispatchers.IO) {
        val firebaseUser = auth.currentUser
        val uid = firebaseUser?.uid?.takeIf { it.isNotBlank() }
            ?: return@withContext Result.failure(IllegalStateException("Google Sign-In required"))
        if (!pkg.isFreePackage) {
            return@withContext Result.failure(IllegalArgumentException("Only free packages can be activated directly"))
        }

        val now = System.currentTimeMillis()
        val userDoc = firestore.collection("users").document(uid)
        val userEmail = firebaseUser.email?.trim().orEmpty()
        val userName = firebaseUser.displayName?.takeIf { it.isNotBlank() }
            ?: userEmail.substringBefore("@").takeIf { it.isNotBlank() }
            ?: "Learner"
        val freeClaimId = "FREE_${sanitizeDocId(pkg.id)}_${uid.take(12)}"

        val unlockedCourseIds = pkg.includedCourseIds.filter { it.isNotBlank() }.toMutableSet()
        val unlockedCourseKeys = mutableSetOf<String>()
        val unlockedCourseDriveIds = mutableSetOf<String>()
        val unlockedQbIds = pkg.includedQbIds.filter { it.isNotBlank() }.toMutableSet()
        val unlockedQbDriveIds = mutableSetOf<String>()
        val unlockedExamCourseIds = pkg.includedExamCourseIds.filter { it.isNotBlank() }.toMutableSet()
        val unlockedExamIds = pkg.includedExamIds.filter { it.isNotBlank() }.toMutableSet()

        pkg.bundleItems.forEach { b ->
            val rawKey = b.courseKey.ifBlank { b.effectiveTitle }
            when (b.type) {
                "course" -> {
                    if (b.effectiveId.isNotBlank()) unlockedCourseIds.add(b.effectiveId)
                    if (b.driveFileId.isNotBlank()) unlockedCourseDriveIds.add(b.driveFileId)
                    AdminCatalogParser.normalizeCourseKey(rawKey).takeIf { it.isNotBlank() }?.let { unlockedCourseKeys.add(it) }
                }
                "qb" -> {
                    if (b.effectiveId.isNotBlank()) unlockedQbIds.add(b.effectiveId)
                    if (b.driveFileId.isNotBlank()) unlockedQbDriveIds.add(b.driveFileId)
                }
                "exam_course" -> if (b.effectiveId.isNotBlank()) unlockedExamCourseIds.add(b.effectiveId)
                "exam" -> if (b.effectiveId.isNotBlank()) unlockedExamIds.add(b.effectiveId)
            }
        }

        val ownerOps = mutableListOf<Pair<com.google.firebase.firestore.DocumentReference, Map<String, Any>>>()
        val ruleGatedOps = mutableListOf<Pair<com.google.firebase.firestore.DocumentReference, Map<String, Any>>>()

        unlockedCourseIds.toList().forEach { cId ->
            val bundleHint = pkg.bundleItems.firstOrNull {
                it.type == "course" && PackageAccessResolver.anyIdMatches(cId, listOf(it.effectiveId))
            }
            val catalogMatch = catalogCourses.firstOrNull {
                PackageAccessResolver.anyIdMatches(cId, listOfNotNull(it.id, it.driveFileId.takeIf(String::isNotBlank)))
            }
            val title = catalogMatch?.title?.takeIf { it.isNotBlank() }
                ?: bundleHint?.effectiveTitle?.takeIf { it.isNotBlank() }
                ?: cId.removePrefix("course_")
            val driveFileId = catalogMatch?.driveFileId?.takeIf { it.isNotBlank() }
                ?: bundleHint?.driveFileId.orEmpty()
            val rawCourseKey = catalogMatch?.courseKey?.takeIf { it.isNotBlank() }
                ?: bundleHint?.courseKey?.takeIf { it.isNotBlank() }
                ?: title
            val normalizedKey = AdminCatalogParser.normalizeCourseKey(rawCourseKey)

            if (driveFileId.isNotBlank()) unlockedCourseDriveIds.add(driveFileId)
            if (normalizedKey.isNotBlank()) unlockedCourseKeys.add(normalizedKey)

            val docId = sanitizeDocId(cId)
            val coursePayload = linkedMapOf<String, Any>(
                "id" to cId,
                "courseId" to cId,
                "userId" to uid,
                "title" to title,
                "name" to title,
                "isEnrolled" to true,
                "enrolledViaPackageId" to pkg.id,
                "transactionId" to freeClaimId,
                "createdAt" to now,
                "enrolledAt" to now,
                "updatedAt" to FieldValue.serverTimestamp()
            ).apply {
                if (normalizedKey.isNotBlank()) put("courseKey", normalizedKey)
                if (driveFileId.isNotBlank()) put("driveFileId", driveFileId)
            }
            ownerOps.add(userDoc.collection("courses").document(docId) to coursePayload)
        }

        unlockedQbIds.toList().forEach { qId ->
            val bundleHint = pkg.bundleItems.firstOrNull {
                it.type == "qb" && PackageAccessResolver.anyIdMatches(qId, listOf(it.effectiveId))
            }
            val catalogMatch = catalogQbFiles.firstOrNull {
                PackageAccessResolver.anyIdMatches(qId, listOfNotNull(it.id, it.driveFileId.takeIf(String::isNotBlank)))
            }
            val driveFileId = catalogMatch?.driveFileId?.takeIf { it.isNotBlank() }
                ?: bundleHint?.driveFileId.orEmpty()
            if (driveFileId.isNotBlank()) unlockedQbDriveIds.add(driveFileId)
        }

        unlockedExamCourseIds.toList().forEach { ecId ->
            val bundleHint = pkg.bundleItems.firstOrNull {
                it.type == "exam_course" && PackageAccessResolver.anyIdMatches(ecId, listOf(it.effectiveId))
            }
            val catalogMatch = catalogExamCourses.firstOrNull {
                PackageAccessResolver.anyIdMatches(
                    ecId,
                    listOfNotNull(it.id, it.excelCourseId.takeIf(String::isNotBlank), it.driveFileId.takeIf(String::isNotBlank))
                )
            }
            if (catalogMatch?.excelCourseId?.isNotBlank() == true) {
                unlockedExamCourseIds.add(catalogMatch.excelCourseId)
            }
            val title = catalogMatch?.title?.takeIf { it.isNotBlank() }
                ?: bundleHint?.effectiveTitle?.takeIf { it.isNotBlank() }
                ?: ecId.removePrefix("exam_course_")
            val docId = sanitizeDocId(ecId)
            val examEnrollPayload = linkedMapOf<String, Any>(
                "id" to ecId,
                "courseId" to ecId,
                "userId" to uid,
                "title" to title,
                "isEnrolled" to true,
                "enrolledViaPackageId" to pkg.id,
                "enrolledAt" to now,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            ownerOps.add(userDoc.collection("examEnrollments").document(docId) to examEnrollPayload)
        }

        val entPayload = linkedMapOf<String, Any>(
            "userId" to uid,
            "lastVerifiedPackageId" to pkg.id,
            "lastVerifiedTransactionId" to freeClaimId,
            "activePackageIds" to FieldValue.arrayUnion(pkg.id),
            "updatedAt" to now,
            "syncedAt" to FieldValue.serverTimestamp()
        ).apply {
            if (userEmail.isNotBlank()) put("userEmail", userEmail)
            if (unlockedCourseIds.isNotEmpty()) {
                put("unlockedCourseIds", FieldValue.arrayUnion(*unlockedCourseIds.toTypedArray()))
            }
            if (unlockedCourseKeys.isNotEmpty()) {
                put("unlockedCourseKeys", FieldValue.arrayUnion(*unlockedCourseKeys.toTypedArray()))
            }
            if (unlockedCourseDriveIds.isNotEmpty()) {
                put("unlockedCourseDriveFileIds", FieldValue.arrayUnion(*unlockedCourseDriveIds.toTypedArray()))
            }
            if (unlockedQbIds.isNotEmpty()) {
                put("unlockedQbIds", FieldValue.arrayUnion(*unlockedQbIds.toTypedArray()))
            }
            if (unlockedQbDriveIds.isNotEmpty()) {
                put("unlockedQbDriveFileIds", FieldValue.arrayUnion(*unlockedQbDriveIds.toTypedArray()))
            }
            if (unlockedExamCourseIds.isNotEmpty()) {
                put("unlockedExamCourseIds", FieldValue.arrayUnion(*unlockedExamCourseIds.toTypedArray()))
            }
            if (unlockedExamIds.isNotEmpty()) {
                put("unlockedExamIds", FieldValue.arrayUnion(*unlockedExamIds.toTypedArray()))
            }
        }
        ownerOps.add(userDoc.collection("sync").document("packageEntitlements") to entPayload)
        ruleGatedOps.add(userDoc.collection("packageEntitlements").document("summary") to entPayload)

        val bundleItemMaps = pkg.bundleItems.map { b ->
            linkedMapOf<String, Any>(
                "id" to b.effectiveId,
                "type" to b.type,
                "courseId" to b.courseId,
                "title" to b.effectiveTitle,
                "courseKey" to b.courseKey,
                "driveFileId" to b.driveFileId
            )
        }
        val enrolledPkgPayload = linkedMapOf<String, Any>(
            "packageId" to pkg.id,
            "packageTitle" to pkg.title,
            "priceText" to pkg.priceText.ifBlank { "Free" },
            "userId" to uid,
            "userName" to userName,
            "transactionId" to "FREE",
            "normalizedTransactionId" to freeClaimId,
            "paymentMethod" to "Free",
            "includedCourseIds" to unlockedCourseIds.toList(),
            "includedQbIds" to unlockedQbIds.toList(),
            "includedExamCourseIds" to unlockedExamCourseIds.toList(),
            "includedExamIds" to unlockedExamIds.toList(),
            "bundleItems" to bundleItemMaps,
            "status" to "active",
            "isEnrolled" to true,
            "enrolledAt" to now,
            "updatedAt" to FieldValue.serverTimestamp()
        ).apply {
            if (userEmail.isNotBlank()) put("userEmail", userEmail)
        }
        ruleGatedOps.add(userDoc.collection("enrolledPackages").document(pkg.id) to enrolledPkgPayload)

        if (userEmail.isNotBlank() && isVerifiedPrimaryAdmin(firebaseUser)) {
            val globalEnrollmentId = "${uid}_${sanitizeDocId(pkg.id)}"
            val globalPayload = linkedMapOf<String, Any>(
                "id" to globalEnrollmentId,
                "packageId" to pkg.id,
                "packageTitle" to pkg.title,
                "priceText" to pkg.priceText.ifBlank { "Free" },
                "userId" to uid,
                "userEmail" to userEmail,
                "userEmailLower" to userEmail.lowercase(java.util.Locale.US),
                "userName" to userName,
                "transactionId" to "FREE",
                "normalizedTransactionId" to freeClaimId,
                "paymentMethod" to "Free",
                "includedCourseIds" to unlockedCourseIds.toList(),
                "includedQbIds" to unlockedQbIds.toList(),
                "includedExamCourseIds" to unlockedExamCourseIds.toList(),
                "includedExamIds" to unlockedExamIds.toList(),
                "bundleItems" to bundleItemMaps,
                "status" to "active",
                "enrolledAt" to now,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            ruleGatedOps.add(firestore.collection("packageEnrollments").document(globalEnrollmentId) to globalPayload)
        }

        val resultEntitlements = PackageEntitlements(
            activePackageIds = setOf(pkg.id),
            unlockedCourseIds = unlockedCourseIds,
            unlockedCourseKeys = unlockedCourseKeys,
            unlockedCourseDriveFileIds = unlockedCourseDriveIds,
            unlockedQbIds = unlockedQbIds,
            unlockedQbDriveFileIds = unlockedQbDriveIds,
            unlockedExamCourseIds = unlockedExamCourseIds,
            unlockedExamIds = unlockedExamIds,
            directEnrolledCourseIds = unlockedCourseIds,
            directEnrolledExamCourseIds = unlockedExamCourseIds,
            updatedAt = now
        )

        suspend fun commitOps(ops: List<Pair<com.google.firebase.firestore.DocumentReference, Map<String, Any>>>) {
            kotlinx.coroutines.withTimeout(12_000L) {
                ops.chunked(BATCH_LIMIT).forEach { chunk ->
                    val batch = firestore.batch()
                    chunk.forEach { (ref, payload) -> batch.set(ref, payload, SetOptions.merge()) }
                    batch.commit().await()
                }
            }
        }

        try {
            commitOps(ownerOps + ruleGatedOps)
            Result.success(resultEntitlements)
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.WRITE, "users/$uid/sync/packageEntitlements", auth)
            Result.failure(IllegalStateException("Network timeout while activating package. Please try again."))
        } catch (e: com.google.firebase.firestore.FirebaseFirestoreException) {
            if (e.code == com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                try {
                    commitOps(ownerOps)
                    Result.success(resultEntitlements)
                } catch (timeout: kotlinx.coroutines.TimeoutCancellationException) {
                    FirestoreErrorHandler.handleFirestoreError(timeout, OperationType.WRITE, "users/$uid/sync/packageEntitlements", auth)
                    Result.failure(IllegalStateException("Network timeout while activating package. Please try again."))
                } catch (inner: Exception) {
                    FirestoreErrorHandler.handleFirestoreError(inner, OperationType.WRITE, "users/$uid/sync/packageEntitlements", auth)
                    Result.failure(inner)
                }
            } else {
                FirestoreErrorHandler.handleFirestoreError(e, OperationType.WRITE, "users/$uid/sync/packageEntitlements", auth)
                Result.failure(e)
            }
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.WRITE, "users/$uid/sync/packageEntitlements", auth)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------------------
    // -------------------------------------------------------------------------
    // Personal Study Data Storage Notice:
    // Personal learning data (words, courses, QB progress, articles, books,
    // exam attempts, and question flags) is stored locally and backed up to
    // the user's Google Drive. Firestore stores only global data (leaderboards,
    // ranks, aggregate question percentages), public catalogs, profile, and
    // authoritative enrollments/entitlements.
    // -------------------------------------------------------------------------

    suspend fun syncProgressSummary(progress: UserProgressEntity): Result<Unit> =
        Result.success(Unit)

    suspend fun syncSingleWord(word: VocabularyWordEntity): Result<Unit> =
        Result.success(Unit)

    suspend fun deleteRemoteWords(wordIds: List<String>): Result<Unit> =
        Result.success(Unit)

    suspend fun syncSingleCourse(course: CourseEntity): Result<Unit> =
        Result.success(Unit)

    suspend fun deleteRemoteCourse(courseId: String): Result<Unit> =
        Result.success(Unit)

    suspend fun syncSingleQuestionProgress(question: QuestionBankEntity): Result<Unit> =
        Result.success(Unit)

    suspend fun syncSingleArticle(article: ArticleEntity): Result<Unit> =
        Result.success(Unit)

    suspend fun deleteRemoteArticle(articleId: String): Result<Unit> =
        Result.success(Unit)

    suspend fun syncBookReadingProgress(bookId: String, title: String, lastReadPage: Int, totalPages: Int): Result<Unit> =
        Result.success(Unit)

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

        val cleanExamId = sanitizeDocId(exam.id)
        val lbPath = "examLeaderboards/$cleanExamId/entries/$uid"
        try {
            // Only globally shared Running-exam leaderboard entries are written to Firestore in ONE
            // atomic WriteBatch (at most 2 ops in 1 commit).
            // Personal marksheet/answer scripts stay local and are backed up to the user's Google Drive.
            if (attempt.isRunningAttempt) {
                val entryRef = firestore.collection("examLeaderboards").document(cleanExamId)
                    .collection("entries").document(uid)
                val existingSnap = entryRef.get().await()

                val batch = firestore.batch()
                var hasBatchOps = false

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
                    batch.set(entryRef, lbPayload, SetOptions.merge())
                    hasBatchOps = true
                }

                // Update Course-level Leaderboard entry in the same WriteBatch
                val cleanCourseId = sanitizeDocId(exam.courseId)
                val courseEntryRef = firestore.collection("examCourseLeaderboards").document(cleanCourseId)
                    .collection("entries").document(uid)
                val combinedAttempts = (courseAttemptsForUser + attempt).distinctBy { it.id }
                val bestPerExam = combinedAttempts
                    .groupBy { it.examId }
                    .values
                    .mapNotNull { list ->
                        list.filter { it.isRunningAttempt }.minByOrNull { it.attemptedAt }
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
                    batch.set(courseEntryRef, coursePayload, SetOptions.merge())
                    hasBatchOps = true
                }

                if (hasBatchOps) {
                    batch.commit().await()
                }
            }

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.WRITE, lbPath, auth)
            Result.failure(e)
        }
    }

    suspend fun fetchExamLeaderboard(examId: String): Result<List<ExamLeaderboardEntry>> = withContext(Dispatchers.IO) {
        val uid = requireUid() ?: return@withContext Result.success(emptyList())
        val cleanExamId = sanitizeDocId(examId)
        val path = "examLeaderboards/$cleanExamId/entries"
        try {
            val entriesCol = firestore.collection("examLeaderboards")
                .document(cleanExamId)
                .collection("entries")
            val snap = entriesCol
                .orderBy("obtainedMarks", Query.Direction.DESCENDING)
                .limit(50)
                .get()
                .await()

            fun mapExamEntry(doc: DocumentSnapshot): ExamLeaderboardEntry {
                val userId = doc.getString("userId") ?: doc.id
                val name = doc.getString("participantName")?.takeIf { it.isNotBlank() } ?: "Learner"
                return ExamLeaderboardEntry(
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
            }

            val topEntries = snap.documents
                .map { mapExamEntry(it) }
                .sortedWith(
                    compareByDescending<ExamLeaderboardEntry> { it.obtainedMarks }
                        .thenBy { it.durationSecondsUsed }
                        .thenByDescending { it.correctCount }
                )
                .mapIndexed { idx, entry -> entry.copy(rank = idx + 1) }
                .toMutableList()

            if (topEntries.none { it.isCurrentUser }) {
                try {
                    val ownSnap = entriesCol.document(uid).get().await()
                    if (ownSnap.exists()) {
                        topEntries.add(mapExamEntry(ownSnap).copy(rank = -1, isCurrentUser = true))
                    }
                } catch (_: Exception) {
                }
            }
            Result.success(topEntries)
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
            val entriesCol = firestore.collection("examCourseLeaderboards")
                .document(cleanCourseId)
                .collection("entries")
            val snap = entriesCol
                .orderBy("totalObtainedMarks", Query.Direction.DESCENDING)
                .limit(50)
                .get()
                .await()

            fun mapCourseEntry(doc: DocumentSnapshot): ExamCourseLeaderboardEntry {
                val userId = doc.getString("userId") ?: doc.id
                val name = doc.getString("participantName")?.takeIf { it.isNotBlank() } ?: "Learner"
                return ExamCourseLeaderboardEntry(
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
            }

            val sorted = snap.documents
                .map { mapCourseEntry(it) }
                .sortedWith(
                    compareByDescending<ExamCourseLeaderboardEntry> { it.totalObtainedMarks }
                        .thenByDescending { it.avgAccuracyPercent }
                        .thenBy { it.totalDurationSeconds }
                )
                .mapIndexed { idx, item -> item.copy(rank = idx + 1) }
                .toMutableList()

            if (sorted.none { it.isCurrentUser }) {
                try {
                    val ownSnap = entriesCol.document(uid).get().await()
                    if (ownSnap.exists()) {
                        sorted.add(mapCourseEntry(ownSnap).copy(rank = -1, isCurrentUser = true))
                    }
                } catch (_: Exception) {
                }
            }

            Result.success(sorted)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.LIST, path, auth)
            Result.failure(e)
        }
    }

    // Exam question flags are personal data and are backed up to Google Drive (not Firestore).
    suspend fun syncExamQuestionFlags(flagsJson: String): Result<Unit> =
        Result.success(Unit)

    suspend fun fetchExamQuestionFlags(): Result<String?> =
        Result.success(null)

    // -------------------------------------------------------------------------
    // Full Bidirectional Hybrid Sync (Room <-> Firestore)
    // -------------------------------------------------------------------------

    suspend fun performFullHybridSync(database: AppDatabase): Result<HybridSyncResult> = withContext(Dispatchers.IO) {
        val uid = requireUid() ?: return@withContext Result.failure(Exception("Sign in to sync with cloud."))
        val userDoc = firestore.collection("users").document(uid)

        try {
            // Pull only authoritative account examEnrollments from Firestore.
            // All personal study data (courses, words, QB progress, articles, books,
            // exam attempts, and question flags) is stored locally and backed up to Google Drive.
            try {
                val remoteEnrollSnap = userDoc.collection("examEnrollments").get().await()
                remoteEnrollSnap.documents.forEach { doc ->
                    val data = doc.data
                    val cId = doc.getString("id") ?: doc.id
                    val enrolled = doc.getBoolean("isEnrolled") ?: false
                    if (enrolled && hasAuthoritativeExamEnrollmentProvenance(data)) {
                        database.examDao().setExamCourseEnrolled(cId, true)
                    }
                }
            } catch (_: Exception) {
            }

            // Refresh local progress summary from Room (no personal data pushed to Firestore)
            val localProgress = database.userProgressDao().getProgressOnce(uid)
            val finalWords = database.vocabularyDao().getAllWordsList()
            val now = System.currentTimeMillis()
            val refreshedProgress = UserProgressEntity(
                userId = uid,
                totalWords = finalWords.size,
                knowCount = finalWords.count { it.status == "know" },
                confusionCount = finalWords.count { it.status == "confusion" },
                dontKnowCount = finalWords.count { it.status == "dont_know" },
                unratedCount = finalWords.count { it.status == "unrated" },
                streakDays = localProgress?.streakDays ?: 1,
                quizCompleted = localProgress?.quizCompleted ?: 0,
                quizTotalScore = localProgress?.quizTotalScore ?: 0,
                lastBackupTimestamp = localProgress?.lastBackupTimestamp ?: 0L,
                lastCloudSyncTimestamp = now
            )
            database.userProgressDao().insertOrUpdate(refreshedProgress)

            Result.success(
                HybridSyncResult(
                    pulledCourses = 0,
                    pulledWords = 0,
                    pulledQb = 0,
                    pulledArticles = 0,
                    pushedCount = 0,
                    syncedAt = now
                )
            )
        } catch (e: Exception) {
            FirestoreErrorHandler.handleFirestoreError(e, OperationType.GET, "users/$uid", auth)
            Log.e(TAG, "Account enrollment sync failed: ${e.message}", e)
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
