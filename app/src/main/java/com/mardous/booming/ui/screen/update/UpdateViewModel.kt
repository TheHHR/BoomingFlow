package com.mardous.booming.ui.screen.update

import android.app.DownloadManager
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.getSystemService
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.map
import androidx.lifecycle.viewModelScope
import com.mardous.booming.core.model.task.Event
import com.mardous.booming.data.remote.github.GitHubService
import com.mardous.booming.data.remote.github.model.GitHubRelease
import com.mardous.booming.util.Preferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.Date

class UpdateViewModel(private val context: Context, private val updateService: GitHubService): ViewModel() {

    private val _updateSearch = MutableLiveData(UpdateSearchResult())
    val updateEventObservable = _updateSearch.map { Event(it) }
    val updateEvent get() = updateEventObservable.value

    val latestRelease get() = updateEvent?.peekContent()?.data

    // Stable releases only; the experimental-updates toggle was removed.
    fun searchForUpdate(fromUser: Boolean, allowExperimental: Boolean = false) =
        viewModelScope.launch(Dispatchers.IO) {
            val current = updateEvent?.peekContent() ?: UpdateSearchResult(executedAtMillis = Preferences.lastUpdateSearch)
            if (current.shouldStartNewSearchFor(fromUser, allowExperimental)) {
                _updateSearch.postValue(
                    current.copy(
                        state = UpdateSearchResult.State.Searching,
                        wasFromUser = fromUser,
                        wasExperimentalQuery = allowExperimental
                    )
                )

                val result = runCatching {
                    updateService.latestRelease(allowExperimental = allowExperimental)
                }
                val executedAtMillis = Date().time
                // One that failed does not count, or the next would be a week away.
                if (result.isSuccess) Preferences.lastUpdateSearch = executedAtMillis
                val newState = if (result.isSuccess) {
                    UpdateSearchResult(
                        state = UpdateSearchResult.State.Completed,
                        data = result.getOrThrow(),
                        executedAtMillis = executedAtMillis,
                        wasFromUser = fromUser,
                        wasExperimentalQuery = allowExperimental
                    )
                } else {
                    UpdateSearchResult(
                        state = UpdateSearchResult.State.Failed,
                        data = null,
                        executedAtMillis = executedAtMillis,
                        wasFromUser = fromUser,
                        wasExperimentalQuery = allowExperimental
                    )
                }
                // The update is installed by now.
                if (newState.data?.isNewer(context) == false) runCatching { removeDownload() }
                _updateSearch.postValue(newState)
            }
        }

    private val downloadManager get() = context.getSystemService<DownloadManager>()

    private val _download = MutableLiveData<UpdateDownload>(UpdateDownload.None)
    val download: LiveData<UpdateDownload> = _download
    private var downloadJob: Job? = null

    /** Goes on with the download of [release], if it was started before. */
    fun resumeDownload(release: GitHubRelease) {
        if (downloadJob?.isActive == true) return
        downloadJob = viewModelScope.launch(Dispatchers.IO) {
            follow(release, Preferences.lastUpdateId)
        }
    }

    fun downloadUpdate(release: GitHubRelease) {
        downloadJob?.cancel()
        _download.value = UpdateDownload.Running(0)
        downloadJob = viewModelScope.launch(Dispatchers.IO) {
            val id = try {
                removeDownload()
                release.getDownloadRequest(context)?.let { downloadManager?.enqueue(it) }
            } catch (e: Exception) {
                Log.e("UpdateViewModel", "Could not start the download", e)
                null
            }
            if (id == null) {
                _download.postValue(UpdateDownload.Failed)
            } else {
                Preferences.lastUpdateId = id
                follow(release, id)
            }
        }
    }

    private suspend fun follow(release: GitHubRelease, id: Long) {
        while (true) {
            val state = downloadState(release, id)
            _download.postValue(state)
            if (state !is UpdateDownload.Running) return
            delay(500)
        }
    }

    private fun downloadState(release: GitHubRelease, id: Long): UpdateDownload {
        val apkName = release.apkName
        if (id == -1L || apkName == null) return UpdateDownload.None
        return downloadManager?.query(DownloadManager.Query().setFilterById(id))?.use { cursor ->
            fun long(column: String) = cursor.getLong(cursor.getColumnIndexOrThrow(column))
            // It may be that of an older release.
            if (!cursor.moveToFirst() ||
                cursor.getString(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)) != apkName) return UpdateDownload.None
            when (long(DownloadManager.COLUMN_STATUS).toInt()) {
                DownloadManager.STATUS_SUCCESSFUL -> {
                    val apk = File(context.getExternalFilesDir(GitHubRelease.UPDATES_DIR), apkName)
                    when {
                        !isUpdate(apk) -> UpdateDownload.Failed
                        !hasOurKey(apk) -> UpdateDownload.OtherKey
                        else -> UpdateDownload.Ready(apk)
                    }
                }
                DownloadManager.STATUS_FAILED -> UpdateDownload.Failed
                else -> {
                    val total = long(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                    val loaded = long(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                    UpdateDownload.Running(if (total > 0) (loaded * 100 / total).toInt() else 0)
                }
            }
        } ?: UpdateDownload.None
    }

    /** Whether [apk] is whole and a newer version of this app. */
    private fun isUpdate(apk: File): Boolean {
        val packages = context.packageManager
        val update = packages.getPackageArchiveInfo(apk.path, 0) ?: return false
        return update.packageName == context.packageName && PackageInfoCompat.getLongVersionCode(update) >
            PackageInfoCompat.getLongVersionCode(packages.getPackageInfo(context.packageName, 0))
    }

    private fun hasOurKey(apk: File): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return true
        val packages = context.packageManager
        fun keys(info: PackageInfo?) = info?.signingInfo?.apkContentsSigners?.toSet()
        val update = keys(packages.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES))
        // Some phones do not tell. The installer checks it anyway.
        return update.isNullOrEmpty() ||
            update == keys(packages.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES))
    }

    /** Takes the file along. */
    private fun removeDownload() {
        val id = Preferences.lastUpdateId
        if (id == -1L) return
        downloadManager?.remove(id)
        Preferences.lastUpdateId = -1L
    }
}
