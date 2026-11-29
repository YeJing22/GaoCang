package com.yejing.artvault.desktop

import java.awt.Desktop
import java.awt.Image
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.awt.image.BufferedImage
import java.io.File
import java.net.URI
import javax.imageio.ImageIO
import javax.swing.JFileChooser
import javax.swing.UIManager
import javax.swing.filechooser.FileNameExtensionFilter

/**
 * Windows 桌面原生集成：
 * - 在资源管理器中定位高亮原图 (`explorer /select,`)；
 * - 系统默认程序打开原图 / 默认浏览器打开画师主页；
 * - 剪贴板读取图片/文件列表（支持从 QQ/微信/浏览器直接 Ctrl+V 入库）与复制原图到剪贴板；
 * - 原生文件夹/图片/另存为对话框。
 */
object DesktopOsActions {

    private val IMAGE_EXTS = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "heic", "heif", "avif")

    fun initLookAndFeel() {
        runCatching {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName())
        }
    }

    fun isSupportedImage(file: File): Boolean =
        file.isFile && file.extension.lowercase() in IMAGE_EXTS

    /** 在 Windows 资源管理器中打开并高亮选中原图文件 */
    fun revealInExplorer(file: File): Boolean = runCatching {
        if (!file.exists()) return false
        ProcessBuilder("explorer.exe", "/select,\"${file.absolutePath}\"").start()
        true
    }.getOrDefault(false)

    /** 用系统默认看图软件打开文件 */
    fun openWithSystemDefault(file: File): Boolean = runCatching {
        if (!file.exists()) return false
        Desktop.getDesktop().open(file)
        true
    }.getOrDefault(false)

    /** 在系统默认浏览器打开画师主页链接 */
    fun openUrlInBrowser(url: String): Boolean = runCatching {
        Desktop.getDesktop().browse(URI(url))
        true
    }.getOrDefault(false)

    /** 复制纯文本到系统剪贴板 */
    fun copyTextToClipboard(text: String) {
        runCatching {
            val sel = java.awt.datatransfer.StringSelection(text)
            Toolkit.getDefaultToolkit().systemClipboard.setContents(sel, null)
        }
    }

    /** 复制原图到系统剪贴板（方便直接粘贴到聊天窗口或绘图软件） */
    fun copyImageToClipboard(file: File): Boolean = runCatching {
        if (!file.isFile) return false
        val img = ImageIO.read(file) ?: return false
        val transferable = object : Transferable {
            override fun getTransferDataFlavors(): Array<DataFlavor> = arrayOf(DataFlavor.imageFlavor)
            override fun isDataFlavorSupported(flavor: DataFlavor): Boolean = flavor == DataFlavor.imageFlavor
            override fun getTransferData(flavor: DataFlavor): Any {
                if (flavor == DataFlavor.imageFlavor) return img
                throw UnsupportedFlavorException(flavor)
            }
        }
        Toolkit.getDefaultToolkit().systemClipboard.setContents(transferable, null)
        true
    }.getOrDefault(false)

    /**
     * 读取剪贴板里的待入库图片：
     * 1. 若剪贴板里是资源管理器复制的文件列表，直接过滤出支持的图片文件；
     * 2. 若剪贴板里是位图（浏览器/QQ/微信复制图片或截图），暂存为临时 PNG 文件返回。
     */
    fun readClipboardImportFiles(): List<File> = runCatching {
        val cb = Toolkit.getDefaultToolkit().systemClipboard
        val contents = cb.getContents(null) ?: return@runCatching emptyList()
        if (contents.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
            @Suppress("UNCHECKED_CAST")
            val files = contents.getTransferData(DataFlavor.javaFileListFlavor) as? List<File>
            val imgs = files.orEmpty().filter(::isSupportedImage)
            if (imgs.isNotEmpty()) return@runCatching imgs
        }
        if (contents.isDataFlavorSupported(DataFlavor.imageFlavor)) {
            val awtImg = contents.getTransferData(DataFlavor.imageFlavor) as? Image ?: return@runCatching emptyList()
            val w = awtImg.getWidth(null)
            val h = awtImg.getHeight(null)
            if (w <= 0 || h <= 0) return@runCatching emptyList()
            val buf = if (awtImg is BufferedImage) {
                awtImg
            } else {
                BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB).also { bi ->
                    val g = bi.createGraphics()
                    g.drawImage(awtImg, 0, 0, null)
                    g.dispose()
                }
            }
            val tmp = File(DesktopPaths.tempClipboardDir(), "paste_${System.currentTimeMillis()}.png")
            ImageIO.write(buf, "png", tmp)
            return@runCatching listOf(tmp)
        }
        emptyList()
    }.getOrDefault(emptyList())

    fun pickDirectory(title: String = "选择稿仓目录", initialDir: File? = null): File? {
        val chooser = JFileChooser(initialDir ?: File(System.getProperty("user.home"))).apply {
            dialogTitle = title
            fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            isAcceptAllFileFilterUsed = false
        }
        return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
    }

    fun pickImageFiles(title: String = "选择要入库的图片", multi: Boolean = true): List<File> {
        val chooser = JFileChooser(File(System.getProperty("user.home"))).apply {
            dialogTitle = title
            isMultiSelectionEnabled = multi
            fileFilter = FileNameExtensionFilter("图片文件 (PNG/JPG/WebP/GIF/BMP)", "png", "jpg", "jpeg", "webp", "gif", "bmp")
        }
        if (chooser.showOpenDialog(null) != JFileChooser.APPROVE_OPTION) return emptyList()
        return if (multi) chooser.selectedFiles.toList().filter(::isSupportedImage)
        else listOfNotNull(chooser.selectedFile).filter(::isSupportedImage)
    }

    fun saveFileCopyDialog(srcFile: File, suggestedName: String): File? {
        val chooser = JFileChooser(File(System.getProperty("user.home"))).apply {
            dialogTitle = "另存原图副本"
            selectedFile = File(suggestedName)
        }
        if (chooser.showSaveDialog(null) != JFileChooser.APPROVE_OPTION) return null
        val dst = chooser.selectedFile ?: return null
        return runCatching {
            srcFile.copyTo(dst, overwrite = true)
            dst
        }.getOrNull()
    }
}
