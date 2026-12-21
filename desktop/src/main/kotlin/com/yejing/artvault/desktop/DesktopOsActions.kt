package com.yejing.artvault.desktop

import com.yejing.artvault.Art
import com.yejing.artvault.Dates
import com.yejing.artvault.Library
import java.awt.Component
import java.awt.Desktop
import java.awt.Image
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.awt.dnd.DnDConstants
import java.awt.dnd.DragGestureListener
import java.awt.dnd.DragGestureRecognizer
import java.awt.dnd.DragSource
import java.awt.image.BufferedImage
import java.io.File
import java.net.URI
import java.nio.file.Files
import javax.imageio.ImageIO
import javax.swing.JFileChooser
import javax.swing.UIManager
import javax.swing.filechooser.FileNameExtensionFilter

/**
 * Windows 桌面原生集成：
 * - 在资源管理器中定位高亮原图 (`explorer /select,`)；
 * - 系统默认程序打开原图 / 默认浏览器打开画师主页；
 * - 生成人类可读文件名的零拷贝硬链接临时副本（供 `Ctrl+C` 多文件复制与 `Alt+左键拖出` 发送到微信/QQ/PS/PureRef，绝不污染或改动 `blobs/`）；
 * - 剪贴板读取图片/文件列表/文本；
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

    /** 读取系统剪贴板中的纯文本（供约稿订单对账一键粘贴 JSON/CSV） */
    fun readClipboardText(): String? = runCatching {
        val cb = Toolkit.getDefaultToolkit().systemClipboard
        val contents = cb.getContents(null) ?: return@runCatching null
        if (contents.isDataFlavorSupported(DataFlavor.stringFlavor)) {
            (contents.getTransferData(DataFlavor.stringFlavor) as? String)?.takeIf { it.isNotBlank() }
        } else null
    }.getOrNull()

    /**
     * 将选中的稿件原图准备为带干净标题文件名的本地临时文件（NTFS 硬链接 0 字节秒建，跨盘自动回退复制）。
     * 发送到微信 / QQ / 画师群时对方收到的是 `2026-10-15_月下立绘.png` 而非 SHA-256 哈希名。
     */
    fun prepareNamedExportFiles(arts: List<Art>, lib: Library?): List<File> {
        if (lib == null || arts.isEmpty()) return emptyList()
        val exportDir = DesktopPaths.tempExportDir()
        // 顺手清理超过 12 小时的旧临时硬链接
        val cutoff = System.currentTimeMillis() - 12L * 3600L * 1000L
        exportDir.listFiles()?.forEach { old ->
            if (old.isFile && old.lastModified() in 1 until cutoff) runCatching { old.delete() }
        }

        val usedNames = HashSet<String>()
        val out = ArrayList<File>(arts.size)
        for (art in arts) {
            val ver = art.primary ?: continue
            val src = lib.image(ver).takeIf { it.isFile } ?: continue
            val datePrefix = Dates.datePart(art.receivedAt).takeIf { it != "未记录" }
            val rawBase = listOfNotNull(
                datePrefix,
                art.title.trim().takeIf { it.isNotEmpty() },
                ver.label.trim().takeIf { it.isNotEmpty() && art.versions.size > 1 },
            ).joinToString("_").ifBlank { "稿件_${art.id.takeLast(6)}" }
            val safeBase = rawBase.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(80)
            val ext = ver.ext.ifBlank { src.extension.ifBlank { "png" } }

            var candidate = "$safeBase.$ext"
            var seq = 2
            while (!usedNames.add(candidate.lowercase())) {
                candidate = "${safeBase}_$seq.$ext"
                seq++
            }
            val dst = File(exportDir, candidate)
            val ok = runCatching {
                if (dst.exists()) dst.delete()
                runCatching {
                    Files.createLink(dst.toPath(), src.toPath())
                }.getOrElse {
                    src.copyTo(dst, overwrite = true)
                }
                dst.isFile
            }.getOrDefault(false)
            if (ok) out += dst else out += src
        }
        return out
    }

    /** 构造同时支持文件列表 (`CF_HDROP`) 与单张位图 (`imageFlavor`) 的剪贴板/拖拽载荷 */
    fun createFilesTransferable(files: List<File>, includeBitmapWhenSingle: Boolean = true): Transferable {
        val singleImg: BufferedImage? = if (includeBitmapWhenSingle && files.size == 1 && files[0].extension.lowercase() != "gif") {
            runCatching { ImageIO.read(files[0]) }.getOrNull()
        } else null
        val flavors = if (singleImg != null) {
            arrayOf(DataFlavor.javaFileListFlavor, DataFlavor.imageFlavor)
        } else {
            arrayOf(DataFlavor.javaFileListFlavor)
        }
        return object : Transferable {
            override fun getTransferDataFlavors(): Array<DataFlavor> = flavors
            override fun isDataFlavorSupported(flavor: DataFlavor): Boolean = flavors.contains(flavor)
            override fun getTransferData(flavor: DataFlavor): Any = when (flavor) {
                DataFlavor.javaFileListFlavor -> files
                DataFlavor.imageFlavor -> singleImg ?: throw UnsupportedFlavorException(flavor)
                else -> throw UnsupportedFlavorException(flavor)
            }
        }
    }

    /** 复制单个图片文件到系统剪贴板（保留文件列表 + 位图双通道） */
    fun copyImageToClipboard(file: File): Boolean = runCatching {
        if (!file.isFile) return false
        Toolkit.getDefaultToolkit().systemClipboard.setContents(createFilesTransferable(listOf(file)), null)
        true
    }.getOrDefault(false)

    /** 复制多件稿件原图到剪贴板（微信/QQ/资源管理器/PureRef/PS 直接 Ctrl+V 粘贴文件） */
    fun copyArtsToClipboard(arts: List<Art>, lib: Library?): Int {
        val files = prepareNamedExportFiles(arts, lib)
        if (files.isEmpty()) return 0
        val ok = runCatching {
            Toolkit.getDefaultToolkit().systemClipboard.setContents(createFilesTransferable(files), null)
            true
        }.getOrDefault(false)
        return if (ok) files.size else 0
    }

    /**
     * 在窗口内所有 AWT 子组件上挂载非侵入式系统级文件拖出识别器：
     * 仅当用户按住 `Alt` 键拖拽（或从「拖出文件」胶囊按下拖拽）时才调用 `dge.startDrag`，
     * 绝不吞噬 Compose 自身的滚轮、滑杆、橡皮筋框选与跨栏拖拽事件。
     */
    fun attachExternalFileDragSource(
        rootComponent: Component,
        shouldStartOsDrag: (isAltDown: Boolean) -> List<File>,
        onDragStarted: (count: Int) -> Unit = {},
    ): List<DragGestureRecognizer> {
        val ds = DragSource.getDefaultDragSource()
        val recognizers = ArrayList<DragGestureRecognizer>()
        val listener = DragGestureListener { dge ->
            val files = shouldStartOsDrag(dge.triggerEvent.isAltDown)
            if (files.isNotEmpty()) {
                runCatching {
                    dge.startDrag(
                        DragSource.DefaultCopyDrop,
                        createFilesTransferable(files, includeBitmapWhenSingle = false),
                    )
                    onDragStarted(files.size)
                }
            }
        }
        fun bindRecursive(comp: Component) {
            runCatching {
                ds.createDefaultDragGestureRecognizer(comp, DnDConstants.ACTION_COPY, listener)?.let(recognizers::add)
            }
            if (comp is java.awt.Container) {
                comp.components.forEach(::bindRecursive)
            }
        }
        bindRecursive(rootComponent)
        return recognizers
    }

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

    private val isWindows: Boolean =
        System.getProperty("os.name").orEmpty().lowercase().contains("win")

    @Volatile
    private var cachedDialogHelper: File? = null

    /** 解析或按需解压内置 Win11 原生文件选择器辅助程序（7 KB，零黑框、支持 Per-Monitor V2 HiDPI 与缩略图/大图标视角） */
    private fun resolveWinDialogHelper(): File? {
        if (!isWindows) return null
        cachedDialogHelper?.takeIf { it.isFile }?.let { return it }
        return runCatching {
            val bytes = DesktopOsActions::class.java
                .getResourceAsStream("/win32/GaoCangDialog.exe")
                ?.use { it.readBytes() }
                ?: return@runCatching null
            val binDir = File(DesktopPaths.baseDir, "bin").apply { mkdirs() }
            val dst = File(binDir, "GaoCangDialog.exe")
            if (!dst.isFile || dst.length() != bytes.size.toLong()) {
                val tmp = File(binDir, "GaoCangDialog.exe.tmp")
                tmp.writeBytes(bytes)
                if (dst.exists()) runCatching { dst.delete() }
                if (!tmp.renameTo(dst)) {
                    dst.writeBytes(bytes)
                    runCatching { tmp.delete() }
                }
            }
            dst.takeIf { it.isFile }?.also { cachedDialogHelper = it }
        }.getOrNull()
    }

    /**
     * 调用 Win11 原生文件/目录对话框；返回：
     * - `null`：辅助程序不可用（非 Windows 或启动异常），调用方回退到 Swing `JFileChooser`；
     * - `emptyList()`：用户点了取消；
     * - 非空列表：用户选中的绝对路径列表。
     */
    private fun runWinNativeDialog(vararg args: String): List<File>? {
        val helper = resolveWinDialogHelper() ?: return null
        return runCatching {
            val cmd = ArrayList<String>(args.size + 1).apply {
                add(helper.absolutePath)
                addAll(args)
            }
            val proc = ProcessBuilder(cmd)
                .redirectErrorStream(false)
                .start()
            val lines = proc.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                reader.readLines().map { it.trim() }.filter { it.isNotEmpty() }
            }
            val code = proc.waitFor()
            if (code == 0) lines.map { File(it) } else emptyList()
        }.getOrNull()
    }

    fun pickDirectory(title: String = "选择稿仓目录", initialDir: File? = null): File? {
        val args = buildList {
            add("--mode"); add("folder")
            add("--title"); add(title)
            initialDir?.takeIf { it.isDirectory }?.let {
                add("--dir"); add(it.absolutePath)
            }
        }.toTypedArray()
        runWinNativeDialog(*args)?.let { picked ->
            return picked.firstOrNull()
        }
        val chooser = JFileChooser(initialDir ?: File(System.getProperty("user.home"))).apply {
            dialogTitle = title
            fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            isAcceptAllFileFilterUsed = false
        }
        return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
    }

    fun pickImageFiles(title: String = "选择要入库的图片", multi: Boolean = true): List<File> {
        val args = buildList {
            add("--mode"); add("open")
            add("--title"); add(title)
            add("--filter")
            add("图片文件 (*.png;*.jpg;*.jpeg;*.webp;*.gif;*.bmp;*.heic;*.heif;*.avif)|*.png;*.jpg;*.jpeg;*.webp;*.gif;*.bmp;*.heic;*.heif;*.avif|所有文件 (*.*)|*.*")
            if (multi) add("--multi")
        }.toTypedArray()
        runWinNativeDialog(*args)?.let { picked ->
            return picked.filter(::isSupportedImage)
        }
        val chooser = JFileChooser(File(System.getProperty("user.home"))).apply {
            dialogTitle = title
            isMultiSelectionEnabled = multi
            fileFilter = FileNameExtensionFilter("图片文件 (PNG/JPG/WebP/GIF/BMP)", "png", "jpg", "jpeg", "webp", "gif", "bmp")
        }
        if (chooser.showOpenDialog(null) != JFileChooser.APPROVE_OPTION) return emptyList()
        return if (multi) chooser.selectedFiles.toList().filter(::isSupportedImage)
        else listOfNotNull(chooser.selectedFile).filter(::isSupportedImage)
    }

    fun pickOrderDataFile(title: String = "选择米画师订单 JSON 或账单 CSV 文件"): File? {
        val args = arrayOf(
            "--mode", "open",
            "--title", title,
            "--filter", "订单数据文件 (*.json;*.csv;*.tsv;*.txt)|*.json;*.csv;*.tsv;*.txt|所有文件 (*.*)|*.*",
        )
        runWinNativeDialog(*args)?.let { picked ->
            return picked.firstOrNull()
        }
        val chooser = JFileChooser(File(System.getProperty("user.home"))).apply {
            dialogTitle = title
            fileFilter = FileNameExtensionFilter("订单数据文件 (JSON/CSV/TXT)", "json", "csv", "tsv", "txt")
        }
        return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
    }

    fun saveFileDialog(
        title: String,
        suggestedName: String,
        filter: String? = null,
        defaultExt: String? = null,
        initialDir: File? = null,
    ): File? {
        val args = buildList {
            add("--mode"); add("save")
            add("--title"); add(title)
            if (suggestedName.isNotBlank()) {
                add("--filename"); add(suggestedName)
            }
            if (!filter.isNullOrBlank()) {
                add("--filter"); add(filter)
            }
            if (!defaultExt.isNullOrBlank()) {
                add("--ext"); add(defaultExt)
            }
            initialDir?.takeIf { it.isDirectory }?.let {
                add("--dir"); add(it.absolutePath)
            }
        }.toTypedArray()
        runWinNativeDialog(*args)?.let { picked ->
            return picked.firstOrNull()
        }
        val chooser = JFileChooser(initialDir ?: File(System.getProperty("user.home"))).apply {
            dialogTitle = title
            selectedFile = File(suggestedName)
            if (!defaultExt.isNullOrBlank()) {
                fileFilter = FileNameExtensionFilter("${defaultExt.uppercase()} 文件 (*.$defaultExt)", defaultExt)
            }
        }
        return if (chooser.showSaveDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
    }

    fun saveFileCopyDialog(srcFile: File, suggestedName: String): File? {
        val ext = srcFile.extension.lowercase().ifBlank { "png" }
        val dst = saveFileDialog(
            title = "另存原图副本",
            suggestedName = suggestedName,
            filter = "${ext.uppercase()} 图片 (*.$ext)|*.$ext|所有文件 (*.*)|*.*",
            defaultExt = ext,
        ) ?: return null
        return runCatching {
            srcFile.copyTo(dst, overwrite = true)
            dst
        }.getOrNull()
    }
}
