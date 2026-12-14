package com.hydro.reedance.comments

import android.content.Context
import com.hydro.reedance.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Test-phase comments: kept in the app's private storage on this device only (`files/comments/local.json`).
 * Demo builds (debug, fastDemo) add a sample discussion to each thread once, so the page can be tried right away.
 */
internal class LocalCommentRepository(context: Context, private val myId: () -> String,
    private val seedSamples: Boolean = BuildConfig.DEMO_BUILD,
    /** The display name now (edited in the account tab): this device's own comments show it, like the server will. */
    private val myName: StateFlow<String?> = MutableStateFlow(null)) : CommentRepository {
    private val file = File(context.applicationContext.filesDir, "comments/local.json")
    private val state = MutableStateFlow<LocalCommentState?>(null)
    private val lock = Mutex()

    override val isLocal: Boolean get() = true

    private suspend fun update(change: (LocalCommentState) -> LocalCommentState): LocalCommentState = lock.withLock {
        withContext(Dispatchers.IO) {
            val current = state.value ?: (if(file.isFile) LocalCommentState.parse(file.readText()) else LocalCommentState())
            val next = change(current)
            if(next != current || !file.isFile) {
                file.parentFile?.mkdirs()
                val temp = File(file.parentFile, "local.json.tmp")
                temp.writeText(next.toJson())
                if(!temp.renameTo(file)) { file.delete(); temp.renameTo(file) }
            }
            state.value = next
            next
        }
    }

    override fun observe(thread: CommentThread): Flow<List<Comment>> = flow {
        update { if(seedSamples) it.seed(thread.key, sampleComments(thread.key, System.currentTimeMillis())) else it }
        emitAll(combine(state, myName) { current, name ->
            current?.thread(thread.key)?.map { stored ->
                val comment = stored.toComment(myId())
                if(comment.mine && name != null) comment.copy(authorName = name) else comment
            }.orEmpty()
        }.distinctUntilChanged())
    }

    override suspend fun post(thread: CommentThread, author: CommentAuthor, text: String, replyTo: Comment?): Comment {
        val stored = StoredComment(
            id = UUID.randomUUID().toString(), thread = thread.key,
            // One level: answering a reply joins its parent's discussion.
            parentId = replyTo?.let { it.parentId ?: it.id },
            authorId = author.id, authorName = author.name, text = text, createdAtMs = System.currentTimeMillis(), likeCount = 0,
            replyToName = replyTo?.authorName,
        )
        update { it.add(stored) }
        return stored.toComment(author.id)
    }

    override suspend fun setLiked(thread: CommentThread, commentId: String, liked: Boolean) { update { it.setLiked(commentId, liked) } }
    override suspend fun report(thread: CommentThread, commentId: String, reason: CommentReportReason) { update { it.report(commentId, reason) } }
    override suspend fun delete(thread: CommentThread, commentId: String) { update { it.delete(commentId) } }
}

/** The commenter on this device: a random id made once and the display name they chose (comments and the account tab). */
internal class CommentProfileStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("comment_profile", Context.MODE_PRIVATE)
    val id: String get() = prefs.getString(ID, null) ?: UUID.randomUUID().toString().also { prefs.edit().putString(ID, it).apply() }
    private val _name = MutableStateFlow(prefs.getString(NAME, null))
    val name: StateFlow<String?> get() = _name
    fun setName(name: String) { prefs.edit().putString(NAME, name).apply(); _name.value = name }
    fun author(): CommentAuthor? = _name.value?.let { CommentAuthor(id, it) }

    private companion object { const val ID = "id"; const val NAME = "name" }
}

/** One repository, profile and config for the whole app. Swap [repository] for the server implementation later. */
internal object CommentServices {
    @Volatile private var profileStore: CommentProfileStore? = null
    @Volatile private var repo: CommentRepository? = null
    @Volatile private var loadedConfig: CommentsConfig? = null
    @Volatile private var likeRepo: ContentLikeRepository? = null

    /** Likes of whole songs (the download page). Swap for the server implementation together with [repository]. */
    fun likes(context: Context): ContentLikeRepository = likeRepo ?: synchronized(this) {
        likeRepo ?: LocalContentLikeRepository(context, demoCounts = BuildConfig.DEMO_BUILD && config(context).demoSamples).also { likeRepo = it }
    }

    fun profile(context: Context): CommentProfileStore = profileStore ?: synchronized(this) {
        profileStore ?: CommentProfileStore(context).also { profileStore = it }
    }

    fun repository(context: Context): CommentRepository = repo ?: synchronized(this) {
        repo ?: run {
            val profile = profile(context)
            LocalCommentRepository(context, { profile.id }, seedSamples = BuildConfig.DEMO_BUILD && config(context).demoSamples, myName = profile.name)
        }.also { repo = it }
    }

    /** `assets/comments_config.json`; a missing or broken file falls back to the defaults. */
    fun config(context: Context): CommentsConfig = loadedConfig ?: synchronized(this) {
        loadedConfig ?: runCatching {
            context.applicationContext.assets.open("comments_config.json").bufferedReader().use { CommentsConfig.parse(it.readText()) }
        }.getOrDefault(CommentsConfig()).also { loadedConfig = it }
    }
}
