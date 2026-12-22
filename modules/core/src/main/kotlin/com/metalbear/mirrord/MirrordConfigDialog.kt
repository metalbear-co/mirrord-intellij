package com.metalbear.mirrord

import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogBuilder
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.TextBrowseFolderListener
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.platform.eel.path.EelPath
import com.intellij.platform.eel.provider.asNioPath
import com.intellij.platform.eel.provider.getEelDescriptor
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.TextComponentEmptyText
import com.intellij.ui.components.fields.ExtendableTextField
import com.intellij.util.ui.JBUI
import java.awt.Dimension
import javax.swing.*
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener

private const val PLACEHOLDER = "Filter configuration files..."
private const val PATH_PLACEHOLDER = "Filter configuration files, or enter a path..."
private const val UNSET_OPTION = "Unset active config"

/**
 * Dialog for selecting configuration files.
 *
 * With [acceptsPath], the search field also takes the path of a config file anywhere on disk, typed or picked with a
 * Browse button. Without it, the text only filters the list.
 */
class MirrordConfigDialog(
    private val project: Project,
    private val title: String,
    private val options: List<String>,
    private val acceptsPath: Boolean = false
) {
    /** What the user confirmed with OK. */
    sealed interface Selection {
        /** One of the options that the dialog was created with. */
        class Option(val option: String) : Selection

        /** A file that the user entered the path of. */
        class File(val file: VirtualFile) : Selection

        /** The user selected the row that unsets the active config, or selected no row and left the field empty. */
        object Unset : Selection
    }

    /**
     * Shows selection dialog and returns user's selection.
     * Dialog contains a search field.
     * @return null if user cancelled
     */
    fun show(): Selection? {
        // Without the project, the dialog can open over the window of another project.
        val dialog = DialogBuilder(project)

        // Add explicit list item to unset active config
        val options = options + UNSET_OPTION
        val jbOptions = JBList(options).apply {
            selectionMode = ListSelectionModel.SINGLE_SELECTION

            // The error is about the text, and OK prefers a selected row over the text, so the error no longer applies.
            addListSelectionListener { if (selectedValue != null) dialog.setErrorText(null) }
        }

        // The platform puts the Browse button inside a field of this type, and next to any other field.
        val searchField = ExtendableTextField().apply {
            val field = this

            // Add an informative placeholder.
            emptyText.text = if (acceptsPath) PATH_PLACEHOLDER else PLACEHOLDER
            if (acceptsPath) {
                // Keep the placeholder visible until the user types. By default it hides while the field has the focus,
                // as it does when the dialog opens, and nothing else says that the field takes a path.
                TextComponentEmptyText.setupPlaceholderVisibility(field)
            }

            document.addDocumentListener(object : DocumentListener {
                override fun insertUpdate(e: DocumentEvent) = updateList()
                override fun removeUpdate(e: DocumentEvent) = updateList()
                override fun changedUpdate(e: DocumentEvent) = updateList()

                private fun updateList() {
                    val searchTerm = field.text
                    // This also clears the selection of the list.
                    jbOptions.setListData(options.filter { it.contains(searchTerm) || it == (UNSET_OPTION) }.toTypedArray())

                    // The error is about the text that the user confirmed with OK, so it no longer applies once the text
                    // changes.
                    dialog.setErrorText(null)
                }
            })
        }

        var selection: Selection? = null

        dialog.apply {
            setCenterPanel(
                createSelectionDialog(jbOptions, if (acceptsPath) withBrowseButton(searchField, jbOptions) else searchField)
            )
            setTitle(title)
            setPreferredFocusComponent(searchField)
            setOkOperation {
                try {
                    selection = confirmedSelection(jbOptions.selectedValue, searchField.text)
                    dialogWrapper.close(DialogWrapper.OK_EXIT_CODE)
                } catch (e: InvalidConfigPathException) {
                    setErrorText(e.message)
                }
            }
        }.show()

        return selection
    }

    /**
     * Decides what OK selects.
     *
     * A selected row wins over the text, because the user had to pick it after typing. Without a selected row, any text
     * is the path of a config file. Filter text alone doesn't say which config to use, so OK shows an error for it, as for
     * a wrong path, instead of guessing that the user meant to unset the active config.
     *
     * @throws InvalidConfigPathException when the user has to correct the path in [text] first.
     */
    private fun confirmedSelection(selectedRow: String?, text: String): Selection = when {
        selectedRow == UNSET_OPTION -> Selection.Unset
        selectedRow != null -> Selection.Option(selectedRow)
        !acceptsPath || text.isBlank() -> Selection.Unset
        else -> Selection.File(findConfigWithProgress(text))
    }

    private fun findConfigWithProgress(text: String): VirtualFile =
        ProgressManager.getInstance().runProcessWithProgressSynchronously<VirtualFile, InvalidConfigPathException>(
            {
                val file = findConfigFile(text) { EelPath.parse(it, project.getEelDescriptor()).asNioPath() }
                LocalFileSystem.getInstance().refreshAndFindFileByNioFile(file)
                    ?: throw InvalidConfigPathException("The IDE cannot open this file. Try again, or choose another file with Browse.")
            },
            "Looking for the mirrord config file…",
            // The file system calls cannot be interrupted, so a Cancel button would do nothing.
            false,
            project
        )

    private fun withBrowseButton(searchField: JTextField, items: JBList<String>): JComponent {
        val descriptor = FileChooserDescriptorFactory.singleFile()
            .withTitle("Choose mirrord Config File")
            // The default place for config files is the `.mirrord` directory, which is hidden.
            .withShowHiddenFiles(true)

        return TextFieldWithBrowseButton(searchField).apply {
            addBrowseFolderListener(object : TextBrowseFolderListener(descriptor, project) {
                override fun onFileChosen(chosenFile: VirtualFile) {
                    super.onFileChosen(chosenFile)

                    // OK prefers a selected row over the path. The new text clears the selection, but the field ignores
                    // a text that it already has, so the row would win when the user browses to the same file again.
                    items.clearSelection()

                    // The focus would stay on the Browse button, where Enter opens the chooser again instead of
                    // confirming the file with OK.
                    searchField.requestFocusInWindow()
                }
            })
        }
    }

    private fun createSelectionDialog(items: JBList<String>, searchField: JComponent): JPanel =
        JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            border = JBUI.Borders.empty(10, 5)
            add(
                searchField.apply {
                    alignmentX = JBScrollPane.LEFT_ALIGNMENT
                    minimumSize = Dimension(350, 30)
                    // The layout shares extra height in proportion to each component's maximum height. A text field has
                    // no limit, so it would take nearly all the height that an error text or a larger dialog adds, and
                    // the list would get none.
                    maximumSize = Dimension(Int.MAX_VALUE, preferredSize.height)
                }
            )
            add(Box.createRigidArea(Dimension(0, 10)))
            add(
                JBScrollPane(
                    items.apply {
                        minimumSize = Dimension(350, 350)
                    }
                ).apply {
                    alignmentX = JBScrollPane.LEFT_ALIGNMENT
                }
            )
        }
}
