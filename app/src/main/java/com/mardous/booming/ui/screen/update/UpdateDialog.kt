package com.mardous.booming.ui.screen.update

import android.app.Dialog
import android.content.DialogInterface
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.net.toUri
import androidx.core.view.isVisible
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mardous.booming.R
import com.mardous.booming.data.remote.github.model.GitHubRelease
import com.mardous.booming.data.remote.github.model.GitHubRelease.ReleaseAsset
import com.mardous.booming.databinding.DialogUpdateInfoBinding
import com.mardous.booming.extensions.create
import com.mardous.booming.extensions.files.getFileProviderUri
import com.mardous.booming.extensions.resources.applyPlayerAccent
import com.mardous.booming.extensions.openUrl
import com.mardous.booming.extensions.resources.setMarkdownText
import com.mardous.booming.extensions.showToast
import org.koin.androidx.viewmodel.ext.android.activityViewModel
import java.io.File

class UpdateDialog : BottomSheetDialogFragment(), View.OnClickListener {

    private var _binding: DialogUpdateInfoBinding? = null
    private val binding get() = _binding!!
    private val viewModel by activityViewModel<UpdateViewModel>()

    private var release: GitHubRelease? = null
    private var download: UpdateDownload = UpdateDownload.None

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app was ended meanwhile. The search at its start shows a new window.
        if (savedInstanceState != null && viewModel.latestRelease == null) dismissAllowingStateLoss()
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        release = viewModel.latestRelease
        if (release != null && release!!.isNewer(requireContext())) {
            _binding = DialogUpdateInfoBinding.inflate(layoutInflater)
            binding.infoAction.setOnClickListener(this)
            binding.downloadAction.setOnClickListener(this)
            binding.versionName.text = release!!.name
            if (release!!.body.isNotEmpty()) {
                binding.versionInfo.setMarkdownText(release!!.body)
            } else {
                binding.versionInfo.isVisible = false
            }
            viewModel.resumeDownload(release!!)
            viewModel.download.observe(this, ::showDownload)
            val dialog = BottomSheetDialog(requireContext()).also {
                it.setContentView(binding.root)
                it.behavior.state = BottomSheetBehavior.STATE_EXPANDED
            }
            return dialog
        }
        return MaterialAlertDialogBuilder(requireContext())
            .setMessage(R.string.the_app_is_up_to_date)
            .setPositiveButton(android.R.string.ok, null)
            .create { it.applyPlayerAccent() }
    }

    override fun onCancel(dialog: DialogInterface) {
        super.onCancel(dialog)
        // While it is downloaded, or ready, only the window is closed.
        if (download is UpdateDownload.None) release?.setIgnored()
    }

    override fun onClick(view: View) {
        when (view) {
            binding.infoAction -> {
                release?.let {
                    requireContext().openUrl(it.url)
                }
            }

            binding.downloadAction -> {
                val ready = download as? UpdateDownload.Ready
                if (ready != null) install(ready.apk) else release?.let(viewModel::downloadUpdate)
            }
        }
    }

    private fun showDownload(state: UpdateDownload) {
        val wasRunning = download is UpdateDownload.Running
        download = state
        val running = state as? UpdateDownload.Running
        binding.progress.isVisible = running != null
        running?.let { binding.progress.setProgressCompat(it.percent, true) }
        binding.downloadAction.isEnabled = running == null
        binding.downloadAction.text = when (state) {
            is UpdateDownload.Running -> getString(R.string.downloading_x_percent, state.percent)
            is UpdateDownload.Ready -> getString(R.string.install_action)
            else -> getString(R.string.download_action)
        }
        if (state is UpdateDownload.OtherKey) {
            binding.versionInfo.isVisible = true
            binding.versionInfo.setText(R.string.update_other_key)
            binding.downloadAction.isEnabled = false
        }
        if (wasRunning) when (state) {
            is UpdateDownload.Ready -> install(state.apk)
            is UpdateDownload.Failed -> showToast(R.string.update_download_failed)
            else -> {}
        }
    }

    private val allowInstalls = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val ready = viewModel.download.value as? UpdateDownload.Ready
        if (ready != null && requireContext().packageManager.canRequestPackageInstalls()) install(ready.apk)
    }

    /** Opens the installer of the system. The first time, Android wants this app to be allowed as a source. */
    private fun install(apk: File) {
        try {
            if (!requireContext().packageManager.canRequestPackageInstalls()) {
                showToast(R.string.allow_installing_updates, Toast.LENGTH_LONG)
                allowInstalls.launch(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${requireContext().packageName}".toUri())
                )
                return
            }
            startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(apk.getFileProviderUri(requireContext()), ReleaseAsset.APK_MIME_TYPE)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            )
        } catch (e: Exception) {
            Log.e("UpdateDialog", "Could not open the installer", e)
            showToast(R.string.update_install_failed)
        }
    }
}