package com.example.data

import android.content.Context
import com.example.R
import com.example.firebase.OperationType
import com.example.firebase.handleFirestoreError
import com.example.model.DocumentaryProject
import com.example.model.DocumentaryScene
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class DocumentaryRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

    private fun projectsCollection(uid: String) =
        db.collection("users").document(uid).collection("documentaries")

    private fun scenesCollection(uid: String, docId: String) =
        projectsCollection(uid).document(docId).collection("scenes")

    fun observeProjects(userId: String): Flow<List<DocumentaryProject>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch for observeProjects." }
        val path = "users/$uid/documentaries"
        emitAll(
            projectsCollection(uid)
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        DocumentaryProject::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeProject(userId: String, docId: String): Flow<DocumentaryProject?> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch for observeProject." }
        val path = "users/$uid/documentaries/$docId"
        emitAll(
            projectsCollection(uid).document(docId)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            DocumentaryProject::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else null
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(ex, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeScenes(userId: String, docId: String): Flow<List<DocumentaryScene>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch for observeScenes." }
        val path = "users/$uid/documentaries/$docId/scenes"
        emitAll(
            scenesCollection(uid, docId)
                .orderBy("orderIndex", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        DocumentaryScene::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun createProject(project: DocumentaryProject): Result<String> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/documentaries"
        return try {
            val uid = requireUserId()
            val docRef = projectsCollection(uid).document()
            docPath = docRef.path

            val payload = buildProjectPayload(uid, project, isCreate = true)
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateProject(docId: String, updates: Map<String, Any?>): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/documentaries/$docId"
        return try {
            val uid = requireUserId()
            require(docId.isNotBlank()) { "Documentary ID cannot be blank" }
            val docRef = projectsCollection(uid).document(docId)
            docPath = docRef.path

            val sanitized = HashMap<String, Any>()
            updates.forEach { (k, v) ->
                if (v != null && k != "id" && k != "userId" && k != "createdAt") {
                    sanitized[k] = v
                }
            }
            sanitized["updatedAt"] = FieldValue.serverTimestamp()
            docRef.update(sanitized).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun replaceProjectScenes(docId: String, scenes: List<DocumentaryScene>): Result<List<String>> {
        var basePath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/documentaries/$docId/scenes"
        return try {
            val uid = requireUserId()
            require(docId.isNotBlank()) { "Documentary ID cannot be blank" }
            val col = scenesCollection(uid, docId)
            basePath = col.path

            val existingSnaps = col.get().await()
            val batch = db.batch()
            existingSnaps.documents.forEach { batch.delete(it.reference) }

            val createdIds = mutableListOf<String>()
            val stamp = System.currentTimeMillis().toString().takeLast(6)
            scenes.take(60).forEachIndexed { idx, scene ->
                val ref = col.document("frame_${idx}_$stamp")
                createdIds.add(ref.id)
                batch.set(ref, buildScenePayload(uid, docId, idx, scene))
            }
            batch.commit().await()
            Result.success(createdIds)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, basePath)
            Result.failure(e)
        }
    }

    suspend fun deleteScene(docId: String, sceneId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/documentaries/$docId/scenes/$sceneId"
        return try {
            val uid = requireUserId()
            require(docId.isNotBlank() && sceneId.isNotBlank()) { "IDs cannot be blank" }
            val ref = scenesCollection(uid, docId).document(sceneId)
            docPath = ref.path
            ref.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun reorderScenes(docId: String, orderedScenes: List<DocumentaryScene>): Result<Unit> {
        var basePath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/documentaries/$docId/scenes"
        return try {
            val uid = requireUserId()
            require(docId.isNotBlank()) { "Documentary ID cannot be blank" }
            val col = scenesCollection(uid, docId)
            basePath = col.path
            val batch = db.batch()
            orderedScenes.forEachIndexed { newIdx, scene ->
                if (scene.id.isNotBlank()) {
                    batch.update(
                        col.document(scene.id),
                        mapOf(
                            "orderIndex" to newIdx.coerceIn(0, 100),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, basePath)
            Result.failure(e)
        }
    }

    suspend fun saveScenesBatch(docId: String, scenes: List<DocumentaryScene>): Result<List<String>> {
        var basePath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/documentaries/$docId/scenes"
        return try {
            val uid = requireUserId()
            require(docId.isNotBlank()) { "Documentary ID cannot be blank" }
            val col = scenesCollection(uid, docId)
            basePath = col.path

            val batch = db.batch()
            val createdIds = mutableListOf<String>()
            scenes.take(60).forEachIndexed { idx, scene ->
                val ref = col.document("scene_${idx}_${System.currentTimeMillis().toString().takeLast(5)}")
                createdIds.add(ref.id)
                batch.set(ref, buildScenePayload(uid, docId, idx, scene))
            }
            batch.commit().await()
            Result.success(createdIds)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, basePath)
            Result.failure(e)
        }
    }

    suspend fun updateScene(docId: String, sceneId: String, updates: Map<String, Any?>): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/documentaries/$docId/scenes/$sceneId"
        return try {
            val uid = requireUserId()
            require(docId.isNotBlank() && sceneId.isNotBlank()) { "IDs cannot be blank" }
            val docRef = scenesCollection(uid, docId).document(sceneId)
            docPath = docRef.path

            val sanitized = HashMap<String, Any>()
            updates.forEach { (k, v) ->
                if (v != null && k != "id" && k != "userId" && k != "docId" && k != "createdAt") {
                    sanitized[k] = v
                }
            }
            sanitized["updatedAt"] = FieldValue.serverTimestamp()
            docRef.update(sanitized).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteProject(docId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/documentaries/$docId"
        return try {
            val uid = requireUserId()
            val projectRef = projectsCollection(uid).document(docId)
            docPath = projectRef.path

            // Delete child scenes first
            val sceneSnaps = scenesCollection(uid, docId).get().await()
            if (!sceneSnaps.isEmpty) {
                val batch = db.batch()
                sceneSnaps.documents.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
            projectRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    private fun buildProjectPayload(
        uid: String,
        project: DocumentaryProject,
        isCreate: Boolean
    ): Map<String, Any> {
        val raw = mutableMapOf<String, Any?>(
            "userId" to uid,
            "title" to project.title.ifBlank { project.topic.take(120) }.take(200),
            "topic" to project.topic.ifBlank { "Untitled Documentary" }.take(500),
            "category" to project.category.take(60),
            "narrationPreset" to project.narrationPreset.take(60),
            "durationMinutes" to project.durationMinutes.coerceIn(1, 120),
            "outputFormat" to project.outputFormat,
            "ultraHdEnabled" to project.ultraHdEnabled,
            "colorGrade" to project.colorGrade.take(40),
            "soundscape" to project.soundscape.take(40),
            "status" to project.status,
            "logline" to project.logline.take(600),
            "historicalPeriod" to project.historicalPeriod.take(200),
            "userTranscript" to project.userTranscript.take(20000),
            "chapters" to project.chapters.take(16).map { it.take(160) },
            "researchSummary" to project.researchSummary.take(6000),
            "establishedFacts" to project.establishedFacts.take(40).map { it.take(400) },
            "disputedAccounts" to project.disputedAccounts.take(40).map { it.take(400) },
            "pronunciationGuide" to project.pronunciationGuide.take(40).map { it.take(200) },
            "sources" to project.sources.take(40),
            "timelineEvents" to project.timelineEvents.take(40),
            "qcScore" to project.qcScore.coerceIn(0, 100),
            "qcSummary" to project.qcSummary.take(2000),
            "qcChecks" to project.qcChecks.take(20),
            "sceneCount" to project.sceneCount.coerceIn(0, 60),
            "exportedVideoPath" to project.exportedVideoPath.take(500),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (isCreate) {
            raw["createdAt"] = FieldValue.serverTimestamp()
        }
        @Suppress("UNCHECKED_CAST")
        return raw.filterValues { it != null } as Map<String, Any>
    }

    private fun buildScenePayload(
        uid: String,
        docId: String,
        orderIndex: Int,
        scene: DocumentaryScene
    ): Map<String, Any> {
        val safeStatus = if (scene.factStatus in listOf("ESTABLISHED", "DISPUTED", "RECONSTRUCTION")) {
            scene.factStatus
        } else {
            "RECONSTRUCTION"
        }
        val raw = mapOf<String, Any?>(
            "userId" to uid,
            "docId" to docId,
            "orderIndex" to orderIndex.coerceIn(0, 100),
            "chapterTitle" to scene.chapterTitle.ifBlank { "Chapter ${orderIndex + 1}" }.take(160),
            "sceneTitle" to scene.sceneTitle.ifBlank { "Scene ${orderIndex + 1}" }.take(200),
            "visualStyle" to scene.visualStyle.ifBlank { "CINEMATIC_ENVIRONMENTAL_SHOT" }.take(60),
            "narrationText" to scene.narrationText.take(5000),
            "visualPrompt" to scene.visualPrompt.take(2000),
            "durationSeconds" to scene.durationSeconds.coerceIn(3, 300),
            "reconstructionLabeled" to scene.reconstructionLabeled,
            "factStatus" to safeStatus,
            "dateLabel" to scene.dateLabel.take(100),
            "locationLabel" to scene.locationLabel.take(160),
            "keyFigures" to scene.keyFigures.take(300),
            "subtitleCue" to scene.subtitleCue.ifBlank { scene.narrationText }.take(5000),
            "soundCue" to scene.soundCue.take(300),
            "transitionStyle" to scene.transitionStyle.ifBlank { "CROSSFADE" }.take(60),
            "citationRef" to scene.citationRef.take(400),
            "disputedNote" to scene.disputedNote.take(600),
            "localImagePath" to scene.localImagePath.take(500),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        @Suppress("UNCHECKED_CAST")
        return raw.filterValues { it != null } as Map<String, Any>
    }
}
