package io.github.microhawk.readingpane

import com.google.gson.Gson
import com.intellij.ide.util.PropertiesComponent
import com.intellij.icons.AllIcons
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.editor.colors.EditorColorsManager
import com.intellij.openapi.fileEditor.FileEditor
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.FileEditorPolicy
import com.intellij.openapi.fileEditor.FileEditorProvider
import com.intellij.openapi.fileEditor.FileEditorState
import com.intellij.openapi.fileEditor.impl.EditorTabTitleProvider
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectManager
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.ValidationInfo
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.UserDataHolderBase
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.LightVirtualFile
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBTextField
import com.intellij.ui.jcef.JBCefApp
import com.intellij.ui.jcef.JBCefBrowser
import com.intellij.util.ui.FormBuilder
import org.cef.browser.CefBrowser
import org.cef.browser.CefFrame
import org.cef.handler.CefDisplayHandlerAdapter
import org.cef.handler.CefLoadHandlerAdapter
import java.awt.BorderLayout
import java.awt.FlowLayout
import java.beans.PropertyChangeListener
import java.net.URI
import java.text.ParseException
import javax.swing.Icon
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.JSpinner
import javax.swing.SpinnerNumberModel
import kotlin.math.ln

private const val home = "https://weread.qq.com/"
private const val defaultTitle = "README.md"
private const val prefix = "readingPane."
private val prefs get() = PropertiesComponent.getInstance()
private val hexColor = Regex("#[0-9a-fA-F]{6}")

internal class ReadingFile : LightVirtualFile(defaultTitle) {
    init { isWritable = false }
}

@Service(Service.Level.PROJECT)
internal class ReadingTab(private val project: Project) {
    private val file = ReadingFile()

    @Suppress("DEPRECATION")
    fun open() {
        FileEditorManager.getInstance(project).openFile(file, true)
    }
}

class OpenReadingPane : AnAction(), DumbAware {
    override fun actionPerformed(e: AnActionEvent) {
        e.project?.service<ReadingTab>()?.open()
    }
}

class ReadingTabTitle : EditorTabTitleProvider {
    override fun getEditorTabTitle(project: Project, file: VirtualFile): String? =
        if (file is ReadingFile) prefs.getValue(prefix + "title")?.takeIf(String::isNotBlank) else null
}

class ReadingEditorProvider : FileEditorProvider, DumbAware {
    override fun accept(project: Project, file: VirtualFile) = file is ReadingFile
    override fun createEditor(project: Project, file: VirtualFile): FileEditor = ReadingEditor(project, file)
    override fun getEditorTypeId() = "reading-pane"
    override fun getPolicy() = FileEditorPolicy.HIDE_OTHER_EDITORS
}

private class ReadingEditor(project: Project, private val file: VirtualFile) : UserDataHolderBase(), FileEditor {
    private val pane = ReadingBrowser(project)
    override fun getComponent() = pane
    override fun getPreferredFocusedComponent() = pane.browserFocus
    override fun getName() = "Reading Pane"
    override fun getFile() = file
    override fun setState(state: FileEditorState) = Unit
    override fun isModified() = false
    override fun isValid() = file.isValid
    override fun addPropertyChangeListener(listener: PropertyChangeListener) = Unit
    override fun removePropertyChangeListener(listener: PropertyChangeListener) = Unit
    override fun dispose() = Disposer.dispose(pane)
}

private enum class Width(val label: String) {
    ORIGINAL("原始宽度"), WIDE("宽版"), FIT("适应编辑区");
    override fun toString() = label
}

private data class Appearance(val zoom: Int, val color: String, val opacity: Int, val width: Width) {
    companion object {
        fun read() = Appearance(
            prefs.getInt(prefix + "zoom", 100).coerceIn(40, 160),
            prefs.getValue(prefix + "color").orEmpty().takeIf(hexColor::matches).orEmpty(),
            prefs.getInt(prefix + "opacity", 100).coerceIn(0, 100),
            Width.entries.firstOrNull { it.name == prefs.getValue(prefix + "width") } ?: Width.ORIGINAL
        )
    }

    fun save() {
        prefs.setValue(prefix + "zoom", zoom, 100)
        prefs.setValue(prefix + "color", color, "")
        prefs.setValue(prefix + "opacity", opacity, 100)
        prefs.setValue(prefix + "width", width.name, Width.ORIGINAL.name)
    }
}

private class ReadingBrowser(private val project: Project) : JPanel(BorderLayout()), Disposable {
    private val browser = if (JBCefApp.isSupported()) JBCefBrowser.createBuilder()
        .setOffScreenRendering(JBCefApp.isOffScreenRenderingModeEnabled())
        .build() else null
    private val gson = Gson()
    private val script = checkNotNull(javaClass.getResource("/document-style.js")).readText()
    private var address = ""
    private var documentView = false
    private var originalZoom = 0.0
    @Volatile private var disposed = false
    private val back = control("后退", AllIcons.Actions.Back) { browser?.cefBrowser?.goBack() }
    private val forward = control("前进", AllIcons.Actions.Forward) { browser?.cefBrowser?.goForward() }
    private val switch = control("文档视图", AllIcons.FileTypes.Text, ::toggleView)
    private val appearanceButton = control("外观", AllIcons.General.Settings, ::editAppearance)
    val browserFocus get() = browser?.component

    init {
        if (browser == null) {
            add(JBLabel("当前 IDE 运行环境没有可用的 JCEF 浏览器。"), BorderLayout.CENTER)
        } else {
            Disposer.register(this, browser)
            add(JPanel(FlowLayout(FlowLayout.LEADING, 2, 0)).apply {
                add(control("微信读书首页", AllIcons.Nodes.HomeFolder) { browser.loadURL(home) })
                add(back)
                add(forward)
                add(control("刷新", AllIcons.Actions.Refresh) { browser.cefBrowser.reload() })
                add(switch)
                add(appearanceButton)
            }, BorderLayout.NORTH)
            add(browser.component, BorderLayout.CENTER)
            back.isEnabled = false
            forward.isEnabled = false
            updateToolbar()
            val client = browser.jbCefClient
            val cef = browser.cefBrowser
            client.addDisplayHandler(object : CefDisplayHandlerAdapter() {
                override fun onAddressChange(browser: CefBrowser?, frame: CefFrame?, url: String?) {
                    if (frame?.isMain != true || url == null) return
                    onEdt {
                        address = url
                        val uri = siteUrl(url)
                        if (isChapter() && uri != null) prefs.setValue(prefix + "location", home.trimEnd('/') + uri.rawPath)
                        if (documentView && !isChapter()) leaveDocumentView()
                        if (documentView) refreshAppearance()
                        updateToolbar()
                    }
                }
            }, cef)
            client.addLoadHandler(object : CefLoadHandlerAdapter() {
                override fun onLoadEnd(browser: CefBrowser, frame: CefFrame, httpStatusCode: Int) {
                    if (frame.isMain) onEdt {
                        if (frame.url == address && documentView) refreshAppearance()
                    }
                }

                override fun onLoadingStateChange(browser: CefBrowser?, isLoading: Boolean, canGoBack: Boolean, canGoForward: Boolean) {
                    onEdt { back.isEnabled = canGoBack; forward.isEnabled = canGoForward }
                }
            }, cef)
            val savedChapter = prefs.getValue(prefix + "location")?.takeIf {
                siteUrl(it)?.path?.startsWith("/web/reader/") == true
            }
            browser.loadURL(savedChapter ?: home)
        }
    }

    private fun siteUrl(url: String): URI? = runCatching { URI(url) }.getOrNull()?.takeIf {
        it.scheme == "https" && it.host == "weread.qq.com" && it.rawUserInfo == null && it.port in setOf(-1, 443)
    }

    private fun isChapter() = siteUrl(address)?.path?.startsWith("/web/reader/") == true

    private fun toggleView() {
        val cef = browser?.cefBrowser ?: return
        if (!isChapter()) return
        if (documentView) leaveDocumentView() else {
            originalZoom = cef.zoomLevel
            documentView = true
            refreshAppearance()
        }
        updateToolbar()
    }

    private fun leaveDocumentView() {
        documentView = false
        applyStyle(false)
        browser?.cefBrowser?.zoomLevel = originalZoom
    }

    private fun refreshAppearance() {
        if (!documentView || !isChapter()) return
        val current = Appearance.read()
        browser?.cefBrowser?.zoomLevel = ln(current.zoom / 100.0) / ln(1.2)
        applyStyle(true, current)
    }

    private fun applyStyle(enabled: Boolean, current: Appearance = Appearance.read()) {
        if (siteUrl(address) == null) return
        val rgb = EditorColorsManager.getInstance().globalScheme.defaultBackground.rgb and 0xffffff
        val backdrop = "#" + rgb.toString(16).padStart(6, '0')
        val args = listOf(enabled, current.color, current.opacity, backdrop, current.width.name)
            .joinToString(", ") { gson.toJson(it) }
        browser?.cefBrowser?.executeJavaScript("($script)($args)", address, 0)
    }

    private fun updateToolbar() {
        switch.isEnabled = isChapter()
        switch.icon = if (documentView) AllIcons.General.Web else AllIcons.FileTypes.Text
        val label = if (documentView) "返回原网页" else "切换到文档视图"
        switch.toolTipText = label
        switch.accessibleContext.accessibleName = label
        appearanceButton.isVisible = documentView
    }

    private fun editAppearance() {
        val current = Appearance.read()
        val titleField = JBTextField(prefs.getValue(prefix + "title").orEmpty(), 18)
        val colorField = JBTextField(current.color, 8)
        val zoom = JSpinner(SpinnerNumberModel(current.zoom, 40, 160, 5))
        val opacity = JSpinner(SpinnerNumberModel(current.opacity, 0, 100, 5))
        val width = ComboBox(Width.entries.toTypedArray()).apply { selectedItem = current.width }
        val body = FormBuilder.createFormBuilder()
            .addLabeledComponent("标签名（留空使用 README.md）", titleField)
            .addLabeledComponent("正文宽度", width)
            .addLabeledComponent("阅读缩放（%）", zoom)
            .addLabeledComponent("背景色（#RRGGBB）", colorField)
            .addLabeledComponent("整页不透明度（%）", opacity)
            .panel
        val dialog = object : DialogWrapper(project) {
            init { title = "文档外观"; init() }
            override fun createCenterPanel(): JComponent = body
            override fun doValidate(): ValidationInfo? {
                if (titleField.text.any { it.isISOControl() || it == '\u2028' || it == '\u2029' }) {
                    return ValidationInfo("标签名须为单行文字", titleField)
                }
                if (colorField.text.trim().let { it.isNotEmpty() && !hexColor.matches(it) }) {
                    return ValidationInfo("请输入 #RRGGBB 颜色，或留空沿用原底色", colorField)
                }
                for (field in listOf(zoom, opacity)) try {
                    field.commitEdit()
                } catch (_: ParseException) {
                    return ValidationInfo("请输入范围内的整数", field)
                }
                return null
            }
        }
        if (!dialog.showAndGet()) return
        val title = titleField.text.trim()
        if (title != prefs.getValue(prefix + "title", "")) {
            prefs.setValue(prefix + "title", title, "")
            for (openProject in ProjectManager.getInstance().openProjects) {
                val manager = FileEditorManager.getInstance(openProject)
                manager.openFiles.filterIsInstance<ReadingFile>().forEach(manager::updateFilePresentation)
            }
        }
        Appearance(zoom.value as Int, colorField.text.trim(), opacity.value as Int, width.selectedItem as Width).save()
        refreshAppearance()
    }

    private fun control(label: String, icon: Icon, action: () -> Unit) = JButton(icon).apply {
        toolTipText = label
        accessibleContext.accessibleName = label
        isBorderPainted = false
        isContentAreaFilled = false
        isRolloverEnabled = true
        model.addChangeListener {
            val highlighted = isEnabled && (model.isRollover || model.isPressed)
            if (isContentAreaFilled != highlighted) isContentAreaFilled = highlighted
        }
        addActionListener { action() }
    }

    private fun onEdt(action: () -> Unit) {
        ApplicationManager.getApplication().invokeLater { if (!disposed) action() }
    }

    override fun dispose() { disposed = true }
}
