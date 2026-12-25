package com.yejing.artvault.desktop

import com.yejing.artvault.Art
import com.yejing.artvault.Dates
import com.yejing.artvault.Library
import com.yejing.artvault.Ver
import com.yejing.artvault.writeBinaryAtomic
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
import com.yejing.artvault.checkForbiddenScanSource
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
 * - 生成人类可读文件名的独立临时副本（供 `Ctrl+C` 多文件复制与 `Alt+左键拖出` 发送到微信/QQ/PS/PureRef，绝不污染或改动 `blobs/`）；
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

    internal data class ImportSources(val images: List<File> = emptyList(), val folder: File? = null, val warning: String? = null)

    /** 单目录进入扫描面板。混合拖入也要跳过当前稿库，避免把缩略图当成新作品。 */
    internal fun resolveImportSources(input: List<File>, root: File): ImportSources {
        val selected = input.distinct()
        val dirs = selected.filter { it.isDirectory }
        val direct = selected.filter(::isSupportedImage)
        if (dirs.size == 1 && direct.isEmpty()) {
            val dir = dirs.single()
            val warning = checkForbiddenScanSource(dir, root)
            return ImportSources(folder = dir.takeIf { warning == null }, warning = warning)
        }
        val files = linkedSetOf<File>()
        val visited = hashSetOf<File>()
        var skipped = false
        fun allowed(file: File): Boolean {
            val ok = !Files.isSymbolicLink(file.toPath()) && checkForbiddenScanSource(file, root) == null
            if (!ok) skipped = true
            return ok
        }
        for (file in direct) if (allowed(file)) files += file.canonicalFile
        for (dir in dirs) {
            dir.walkTopDown().maxDepth(4)
                .onEnter { allowed(it) && visited.add(it.canonicalFile) }
                .onFail { _, _ -> skipped = true }
                .filter { isSupportedImage(it) && !Files.isSymbolicLink(it.toPath()) }
                .forEach { files += it.canonicalFile }
        }
        val warning = when {
            skipped -> "已跳过稿库内部、链接或无法读取的目录"
            files.isEmpty() -> "未找到支持的图片"
            else -> null
        }
        return ImportSources(files.toList(), warning = warning)
    }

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

    /** 只交付原图。每次复制使用独立目录，后续拖出和第三方编辑都不能写回共用的 blob。 */
    fun prepareNamedExportFiles(
        arts: List<Art>, lib: Library?, selected: Ver? = null, directory: File = DesktopPaths.tempExportDir(),
    ): List<File> {
        if (lib == null || arts.isEmpty() || selected != null && arts.size != 1) return emptyList()
        val cutoff = System.currentTimeMillis() - 12L * 3600L * 1000L
        directory.listFiles().orEmpty().forEach { old ->
            if (Files.isSymbolicLink(old.toPath()) || old.lastModified() !in 1 until cutoff) return@forEach
            if (old.isFile) runCatching { old.delete() }
            else if (old.name.startsWith("transfer-") && old.isDirectory) {
                old.listFiles().orEmpty().filter { it.isFile && it.lastModified() in 1 until cutoff }.forEach { it.delete() }
                old.delete() // 有用户新内容时目录非空，不递归删除
            }
        }
        val exportDir = runCatching { Files.createTempDirectory(directory.toPath(), "transfer-").toFile() }
            .getOrNull() ?: return emptyList()
        val usedNames = HashSet<String>()
        val out = ArrayList<File>(arts.size)
        for (art in arts) {
            val ver = if (selected != null) art.versions.find { it == selected } else art.primary
            if (ver == null || ver.ext.isBlank() || !ver.ext.all(Char::isLetterOrDigit)) continue
            val src = lib.blob(ver) ?: continue
            val date = Dates.datePart(art.receivedAt).takeIf { it != "未记录" }
            val raw = listOfNotNull(date, art.title.trim().ifBlank { null },
                ver.label.trim().takeIf { it.isNotEmpty() && art.versions.size > 1 })
                .joinToString("_").ifBlank { "稿件_${art.id.takeLast(6)}" }
            val base = raw.replace(Regex("""[\\/:*?"<>|\u0000-\u001f]"""), "_").take(96).trimEnd('.', ' ').ifBlank { "稿件" }
            var name = "$base.${ver.ext}"
            var seq = 2
            while (!usedNames.add(name.lowercase())) name = "${base}_${seq++}.${ver.ext}"
            val dst = File(exportDir, name)
            if (copyOriginal(src, dst)) out += dst
        }
        if (out.isEmpty()) exportDir.delete()
        return out
    }

    internal fun copyOriginal(src: File, dst: File): Boolean = runCatching {
        if (!src.isFile || Files.isSymbolicLink(src.toPath()) || Files.isSymbolicLink(dst.toPath())) return false
        if (dst.exists() && Files.isSameFile(src.toPath(), dst.toPath())) return false
        val size = src.length()
        val modified = src.lastModified()
        size > 0L && writeBinaryAtomic(dst) { output ->
            src.inputStream().use { it.copyTo(output) } == size && src.length() == size && src.lastModified() == modified
        }
    }.getOrDefault(false)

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
    fun copyArtsToClipboard(arts: List<Art>, lib: Library?, selected: Ver? = null): Int {
        val files = runCatching { prepareNamedExportFiles(arts, lib, selected) }.getOrNull() ?: return 0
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
            val files = runCatching { shouldStartOsDrag(dge.triggerEvent.isAltDown) }.getOrDefault(emptyList())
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

    fun saveFileCopyDialog(srcFile: File, suggestedName: String, root: File?): File? {
        val ext = srcFile.extension.lowercase().ifBlank { "png" }
        val dst = saveFileDialog(
            title = "另存原图副本",
            suggestedName = suggestedName,
            filter = "${ext.uppercase()} 图片 (*.$ext)|*.$ext|所有文件 (*.*)|*.*",
            defaultExt = ext,
        ) ?: return null
        if (root != null) {
            val target = dst.canonicalFile.toPath()
            check(listOf("meta", "blobs", "thumbs", ".artvault").none { target.startsWith(File(root, it).canonicalFile.toPath()) }) {
                "请另存到稿库管理目录之外"
            }
        }
        check(copyOriginal(srcFile, dst)) { "无法另存原图，已保留目标文件" }
        return dst
    }
}
