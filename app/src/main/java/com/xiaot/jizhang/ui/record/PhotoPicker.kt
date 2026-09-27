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
import com.xiaot.jizhang.util.PhotoResultPolicy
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
    ) { _ ->
        val name = pendingCameraName
        pendingCameraName = null
        if (name == null) return@rememberLauncherForActivityResult

        // ==================== bug 17 修复 ====================
        // 【不能只看 success】success 来自 resultCode == RESULT_OK，
        // 但很多安卓相机 App 明明已经把照片写进我们给的 URI 了，却回传 RESULT_CANCELED。
        // 老代码在这种情况下走 else 分支，把刚拍好的照片当"取消"删掉，
        // 用户看到的现象就是「记账时添加照片，记录里没变化」——照片静默丢失。
        //
        // 现在改成只看文件本身：存在且字节数大于 0 才算拍到。
        val file = photoStore.newFile(name)
        val exists = file.exists()
        val captured = PhotoResultPolicy.cameraCaptured(
            fileExists = exists,
            fileBytes = if (exists) file.length() else 0L
        )
        if (captured) {
            onPicked(name)
        } else {
            // 用户是真的取消了，把占位的空文件清掉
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
        var copied = false
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output ->
                    input.copyTo(output)
                    copied = true
                }
            }
        }
        val targetExists = target.exists()
        val ok = PhotoResultPolicy.galleryCopied(
            copySucceeded = copied,
            fileExists = targetExists,
            fileBytes = if (targetExists) target.length() else 0L
        )
        if (ok) {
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
