package com.xiaot.jizhang.ui.record

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import com.xiaot.jizhang.util.PhotoStore
import java.io.File

/**
 * 拍照 / 从相册选图（PRD 5.1、6.1、6.2）。
 *
 * 两条硬性规定：
 *  - 拍的照片直接落到 App 私有目录，数据库里**只存文件名**
 *  - 从相册选的图要**复制一份**进来，不能只记原图路径（原图随时可能被删）
 */
class PhotoPickerHandle(
    val takePhoto: () -> Unit,
    val pickFromGallery: () -> Unit
)

@Composable
fun rememberPhotoPicker(
    photoStore: PhotoStore,
    onPicked: (String?) -> Unit
): PhotoPickerHandle {
    val context = LocalContext.current
    var pendingCameraName by remember { mutableStateOf<String?>(null) }

    // ---- 拍照 ----
    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        val name = pendingCameraName
        pendingCameraName = null
        if (success && name != null) {
            onPicked(name)
        } else if (name != null) {
            // 用户取消了拍照，把占位的空文件清掉
            photoStore.delete(name)
        }
    }

    // ---- 相册选图 ----
    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val name = photoStore.newFileName()
        val target = photoStore.newFile(name)
        val ok = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            } ?: false
        }.getOrDefault(false)
        if (ok == true && target.exists() && target.length() > 0L) {
            onPicked(name)
        } else {
            runCatching { target.delete() }
            onPicked(null)
        }
    }

    return remember(photoStore) {
        PhotoPickerHandle(
            takePhoto = {
                val name = photoStore.newFileName()
                pendingCameraName = name
                val file: File = photoStore.newFile(name)
                val uri = FileProvider.getUriForFile(
                    context,
                    context.packageName + ".fileprovider",
                    file
                )
                cameraLauncher.launch(uri)
            },
            pickFromGallery = {
                galleryLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            }
        )
    }
}
