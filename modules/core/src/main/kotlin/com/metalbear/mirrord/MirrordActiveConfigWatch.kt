package com.metalbear.mirrord

import com.intellij.notification.NotificationType
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.vfs.AsyncFileListener
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.openapi.vfs.newvfs.events.VFileDeleteEvent
import com.intellij.openapi.vfs.newvfs.events.VFileEvent
import com.intellij.openapi.vfs.newvfs.events.VFileMoveEvent

class MirrordActiveConfigWatch(private val service: MirrordProjectService) : AsyncFileListener {
    /**
     * @param url null means that the file has been removed
     */
    class ConfigMovedTo(val url: String?)

    /**
     * Searches for deletions and renames of the active config file (or any of its parent directories).
     * When the change has been applied to the VFS, a warning notification is displayed to the user
     * and the active config file reference is updated.
     */
    override fun prepareChange(events: MutableList<out VFileEvent>): AsyncFileListener.ChangeApplier? {
        val result: ConfigMovedTo? = service
            .activeConfig
            ?.url
            ?.let { activeUrl ->
                events
                    .filter {
                        // The config is inside a directory only when its URL continues with `/` after the directory's.
                        // Without the `/`, a file or directory named `staging` would match `staging.json`.
                        it.file?.let { file -> activeUrl == file.url || activeUrl.startsWith(file.url + "/") } ?: false
                    }
                    .firstNotNullOfOrNull {
                        when (it) {
                            is VFileDeleteEvent -> ConfigMovedTo(null)
                            is VFileMoveEvent -> ConfigMovedTo(activeUrl.replace(it.oldParent.url, it.newParent.url))
                            else -> null
                        }
                    }
            }

        return result?.let {
            object : AsyncFileListener.ChangeApplier {
                override fun afterVfsChange() {
                    val newActiveConfig = it.url?.let { url ->
                        ReadAction.compute<VirtualFile, Exception> {
                            VirtualFileManager.getInstance().findFileByUrl(url)
                        }
                    }

                    service.activeConfig = newActiveConfig

                    val notification = if (newActiveConfig == null) {
                        service.notifier.notification(
                            "mirrord active config has been removed",
                            NotificationType.WARNING
                        )
                            .withDontShowAgain(MirrordSettingsState.NotificationId.ACTIVE_CONFIG_REMOVED)
                    } else {
                        service.notifier.notification(
                            "mirrord active config has been moved to ${newActiveConfig.presentableUrl}",
                            NotificationType.WARNING
                        )
                            .withDontShowAgain(MirrordSettingsState.NotificationId.ACTIVE_CONFIG_MOVED)
                    }

                    notification.fire()

                    return
                }
            }
        }
    }
}
