package me.eigenraven.lwjgl3ify.relauncher;

import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.event.ItemEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.lang.management.ManagementFactory;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import javax.management.MBeanServer;
import javax.management.ObjectName;
import javax.swing.ComboBoxModel;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.filechooser.FileFilter;
import javax.swing.text.DefaultEditorKit;

import org.apache.commons.lang3.StringUtils;

import com.google.common.base.Throwables;

/** Implements the UI components of the relauncher */
/*
 * Dev note on recompiling forms:
 * 1. Import into IntelliJ as a gradle project
 * 2. In gradle settings, change Build with: from Gradle to IntelliJ
 * 3. Open the .form file in the form editor and use the main menu Build->Recompile 'currentfile.form' function
 * 4. You might have to remove the build/libs and build/distributions files afterwards, IntelliJ messes with Gradle's
 * caching
 */
public class RelauncherUserInterface {

    private final Relauncher relauncher;
    private boolean swingInitialized = false;
    public boolean runClicked = false;

    public RelauncherUserInterface(Relauncher relauncher) {
        this.relauncher = relauncher;
    }

    // Only call from the Swing thread
    private void initSwingIfNeeded() {
        if (swingInitialized) {
            return;
        }
        swingInitialized = true;
        final ClassLoader original = Thread.currentThread()
            .getContextClassLoader();
        final ClassLoader mcLoader = RelauncherUserInterface.class.getClassLoader();
        Thread.currentThread()
            .setContextClassLoader(mcLoader);
        try {
            System.setProperty("awt.useSystemAAFontSettings", "on");
            if (System.getProperty("os.name")
                .toLowerCase(Locale.ROOT)
                .contains("linux")) {
                final String waylandDisplay = System.getenv("WAYLAND_DISPLAY");
                final String sessionType = System.getenv("XDG_SESSION_TYPE");
                if ((waylandDisplay != null && !waylandDisplay.isEmpty())
                    || "wayland".equalsIgnoreCase(sessionType)) {
                    System.setProperty("_JAVA_AWT_WM_NONREPARENTING", "1");
                    System.setProperty("sun.awt.noerasebackground", "true");
                }
                UIManager.setLookAndFeel("javax.swing.plaf.nimbus.NimbusLookAndFeel");
            } else {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            }
        } catch (Exception e) {
            Relauncher.logger.warn("Could not initialize GUI theme", e);
        }
        Thread.currentThread()
            .setContextClassLoader(original);
    }

    private void invokeOnSwingThread(boolean wait, Runnable runnable) {
        try {
            if (wait) {
                SwingUtilities.invokeAndWait(runnable);
            } else {
                SwingUtilities.invokeLater(runnable);
            }
        } catch (InterruptedException e) {
            Thread.currentThread()
                .interrupt();
        } catch (InvocationTargetException e) {
            throw Throwables.propagate(e.getCause());
        }
    }

    public void downloadWithGui(Downloader dler) {
        invokeOnSwingThread(true, () -> {
            initSwingIfNeeded();

            final int totalTasks = dler.remainingTasks();
            final JDialog progressDialog = new JDialog(
                null,
                "Lwjgl3ify Library Downloader",
                Dialog.ModalityType.APPLICATION_MODAL);
            progressDialog.setMinimumSize(new Dimension(400, 128));
            progressDialog.setSize(new Dimension(400, 128));
            progressDialog.setLocationRelativeTo(null);
            progressDialog.setResizable(false);
            progressDialog.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);

            final ProgressDialog dialogContent = new ProgressDialog();
            dialogContent.loadTranslations();
            progressDialog.add(dialogContent.panel);

            dialogContent.progressBar.setMinimum(0);
            dialogContent.progressBar.setMaximum(Math.max(1, totalTasks));
            dialogContent.progressBar.setValue(0);
            dialogContent.cancelButton.addActionListener(al -> { relauncher.runtimeExit(1); });

            final Thread dlThread = new Thread(dler::runDownloads, "Download thread");
            dlThread.setContextClassLoader(RelauncherUserInterface.class.getClassLoader());
            dlThread.setDaemon(true);

            final AtomicBoolean normallyTerminated = new AtomicBoolean(false);
            final AtomicReference<Throwable> dlException = new AtomicReference<>(null);
            dlThread.setUncaughtExceptionHandler((_thread, exception) -> dlException.set(exception));

            final Timer updater = new Timer(50, null);
            updater.addActionListener(al -> {
                final int remaining = dler.remainingTasks();
                dialogContent.progressBar.setValue(Math.max(0, totalTasks - remaining));
                final String files = StringUtils.join(dler.busyDownloads, ", ");
                dialogContent.filesLabel.setText(files);
                if (!dlThread.isAlive()) {
                    updater.stop();
                    final Throwable exception = dlException.get();
                    if (exception != null) {
                        dialogContent.filesLabel.setText(
                            "Exception happened when downloading required files, check the log for details.\n"
                                + exception);
                        progressDialog.dispose();
                        return;
                    }
                    normallyTerminated.set(true);
                    progressDialog.dispose();
                }
            });
            updater.start();

            progressDialog.addWindowListener(new WindowAdapter() {

                @Override
                public void windowClosed(WindowEvent e) {
                    updater.stop();
                    if (!normallyTerminated.get() && dlException.get() == null) {
                        relauncher.runtimeExit(1);
                    }
                }

                @Override
                public void windowOpened(WindowEvent e) {
                    dlThread.start();
                }
            });

            progressDialog.setVisible(true);
            final Throwable exception = dlException.get();
            if (exception != null) {
                throw Throwables.propagate(exception);
            }
        });
    }

    private static long getTotalMemoryBytes() {
        try {
            MBeanServer mBeanServer = ManagementFactory.getPlatformMBeanServer();
            ObjectName osBean = new ObjectName("java.lang", "type", "OperatingSystem");
            // JDK 14+ replaced TotalPhysicalMemorySize with TotalMemorySize
            try {
                Object modern = mBeanServer.getAttribute(osBean, "TotalMemorySize");
                if (modern != null) {
                    long val = Long.parseLong(modern.toString());
                    if (val > 0L) {
                        return val;
                    }
                }
            } catch (Exception ignored) {}
            Object attribute = mBeanServer.getAttribute(osBean, "TotalPhysicalMemorySize");
            if (attribute != null) {
                long val = Long.parseLong(attribute.toString());
                if (val > 0L) {
                    return val;
                }
            }
        } catch (Exception ignored) {}
        // Fallback: 8 GiB (in bytes, NOT kilobytes)
        return 8L * 1024L * 1024L * 1024L;
    }

    public void startSettingsIfNeeded() {
        if (RelauncherConfig.config.hideSettingsOnLaunch) {
            // The settings GUI is skipped, so nobody will ever click the "Run" button.
            // Approve the relaunch with the saved config here, otherwise Relauncher.run()
            // sees runClicked == false and silently exits without starting the game.
            // TODO: Show a countdown and add a way to show settings again
            runClicked = true;
            return;
        }
        invokeOnSwingThread(true, () -> {
            initSwingIfNeeded();
            final JDialog settingsDialog = new JDialog(
                null,
                "Lwjgl3ify settings",
                Dialog.ModalityType.APPLICATION_MODAL);
            settingsDialog.setMinimumSize(new Dimension(800, 600));
            settingsDialog.setSize(new Dimension(800, 600));
            settingsDialog.setLocationRelativeTo(null);
            settingsDialog.setResizable(true);
            settingsDialog.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);

            final SettingsDialog contents = new SettingsDialog();
            contents.loadTranslations();
            settingsDialog.add(contents.rootPanel);

            // Configure memory sliders
            final long totalSystemMemory = getTotalMemoryBytes();
            final long totalSystemMemoryMBLong = (totalSystemMemory + (1024L * 1024L - 1L)) / (1024L * 1024L);
            final int totalSystemMemoryMB = (int) Math.max(1024L, Math.min(Integer.MAX_VALUE, totalSystemMemoryMBLong));
            contents.optMinMemory.setMinimum(256);
            contents.optMaxMemory.setMinimum(256);
            contents.optMinMemory.setMaximum(totalSystemMemoryMB);
            contents.optMaxMemory.setMaximum(totalSystemMemoryMB);
            int memTickSpacing = 1024;
            while ((totalSystemMemoryMB / memTickSpacing) > 9) {
                memTickSpacing *= 2;
            }
            contents.optMinMemory.setLabelTable(null);
            contents.optMaxMemory.setLabelTable(null);
            contents.optMinMemory.setMajorTickSpacing(memTickSpacing);
            contents.optMaxMemory.setMajorTickSpacing(memTickSpacing);

            // Update labels
            updateSelectedJavaVersionLabel(contents);

            // Set settings values
            final RelauncherConfig.ConfigObject initCfg = RelauncherConfig.config;
            final String[] cachedJavas = initCfg.javaInstallationsCache != null ? initCfg.javaInstallationsCache.clone()
                : new String[0];
            final DefaultComboBoxModel<String> modelJavaPaths = new DefaultComboBoxModel<>(cachedJavas);
            contents.comboJavaExecutable.setModel(modelJavaPaths);
            if (modelJavaPaths.getSize() > 0) {
                contents.comboJavaExecutable
                    .setSelectedIndex(Math.max(0, Math.min(initCfg.javaInstallation, modelJavaPaths.getSize() - 1)));
            }
            contents.comboJavaExecutable.addActionListener(al -> updateSelectedJavaVersionLabel(contents));
            contents.optMinMemory.setValue(Math.max(256, Math.min(initCfg.minMemoryMB, totalSystemMemoryMB)));
            contents.optMaxMemory.setValue(Math.max(256, Math.min(initCfg.maxMemoryMB, totalSystemMemoryMB)));
            contents.optGC.setModel(new GCComboModel());
            contents.optGC.setSelectedItem(initCfg.garbageCollector);
            contents.optMavenDownloadPath.setText(
                initCfg.mavenDownloadPath != null && !initCfg.mavenDownloadPath.isEmpty() ? initCfg.mavenDownloadPath
                    : relauncher.defaultMavenDownloadPath()
                        .toAbsolutePath()
                        .toString());
            contents.optCustom.getDocument()
                .putProperty(DefaultEditorKit.EndOfLineStringProperty, "\n");
            contents.optCustom.setText(initCfg.customOptionsToQuotedString());
            contents.optForwardLogs.setSelected(initCfg.forwardLogs);
            contents.optShowConsole.setSelected(initCfg.showConsole);
            contents.optShowConsole.setEnabled(!contents.optForwardLogs.isSelected());
            contents.optForwardLogs.addItemListener(
                e -> { contents.optShowConsole.setEnabled(e.getStateChange() == ItemEvent.DESELECTED); });
            contents.optDebugAgent.setSelected(initCfg.allowDebugger);
            contents.optDebugSuspend.setSelected(initCfg.waitForDebugger);
            contents.optMixinDebug.setSelected(initCfg.mixinDebug);
            contents.optMixinExport.setSelected(initCfg.mixinDebugExport);
            contents.optMixinCount.setSelected(initCfg.mixinDebugCount);
            contents.optFmlDebugAts.setSelected(initCfg.fmlDebugAts);
            contents.optRfbDumpClasses.setSelected(initCfg.rfbDumpClasses);
            contents.optRfbDumpTransformers.setSelected(initCfg.rfbDumpPerTransformer);
            contents.optHideOnFutureLaunches.setSelected(initCfg.hideSettingsOnLaunch);
            // do not show for now
            contents.optHideOnFutureLaunches.setEnabled(false);
            contents.optHideOnFutureLaunches.setVisible(false);

            // Instant population from already-cached valid paths (<1ms) so the dialog opens immediately without
            // blocking the Swing EDT on Windows registry / disk scans; full scan runs asynchronously in background.
            populateCachedJavaInstalls(contents);
            updateSelectedJavaVersionLabel(contents);
            refreshJavaInstallsAsync(contents, false);

            settingsDialog.addWindowListener(new WindowAdapter() {

                @Override
                public void windowClosing(WindowEvent e) {
                    saveConfig(contents);
                }
            });

            contents.buttonRefreshJavas.addActionListener(al -> {
                refreshJavaInstallsAsync(contents, true);
            });

            contents.buttonAddJava.addActionListener(al -> {
                final JFileChooser jfc = new JFileChooser();
                jfc.setFileSelectionMode(JFileChooser.FILES_ONLY);
                jfc.setDialogType(JFileChooser.OPEN_DIALOG);
                jfc.setDialogTitle("Pick java executable");
                final FileFilter fileFilter = new FileFilter() {

                    @Override
                    public boolean accept(File f) {
                        if (f == null) {
                            return false;
                        }
                        final String name = f.getName();
                        return !f.isFile() || name.equalsIgnoreCase("java")
                            || name.equalsIgnoreCase("javaw")
                            || name.equalsIgnoreCase("java.exe")
                            || name.equalsIgnoreCase("javaw.exe");
                    }

                    @Override
                    public String getDescription() {
                        return "Java binaries";
                    }
                };
                jfc.addChoosableFileFilter(fileFilter);
                jfc.setFileFilter(fileFilter);
                final int result = jfc.showOpenDialog(settingsDialog);
                if (result == JFileChooser.APPROVE_OPTION) {
                    final String path = jfc.getSelectedFile()
                        .getAbsolutePath();
                    final DefaultComboBoxModel<String> model = (DefaultComboBoxModel<String>) contents.comboJavaExecutable
                        .getModel();
                    model.addElement(path);
                    model.setSelectedItem(path);
                    refreshJavaInstallsAsync(contents, false);
                    updateSelectedJavaVersionLabel(contents);
                }
            });

            contents.buttonBrowseMavenPath.addActionListener(al -> {
                final JFileChooser dirChooser = new JFileChooser();
                dirChooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
                dirChooser.setDialogType(JFileChooser.OPEN_DIALOG);
                dirChooser.setDialogTitle("Select library cache directory");
                final String currentText = contents.optMavenDownloadPath.getText()
                    .trim();
                if (!currentText.isEmpty()) {
                    final File currentDir = new File(currentText);
                    if (currentDir.isDirectory()) {
                        dirChooser.setCurrentDirectory(currentDir);
                    }
                }
                final int result = dirChooser.showOpenDialog(settingsDialog);
                if (result == JFileChooser.APPROVE_OPTION && dirChooser.getSelectedFile() != null) {
                    contents.optMavenDownloadPath.setText(
                        dirChooser.getSelectedFile()
                            .getAbsolutePath());
                }
            });

            contents.buttonPreviewJavaOpts.addActionListener(al -> {
                saveConfig(contents);
                JOptionPane.showMessageDialog(
                    settingsDialog,
                    String.join(System.lineSeparator(), RelauncherConfig.config.toJvmArgs()),
                    "Java",
                    JOptionPane.INFORMATION_MESSAGE);
            });

            contents.buttonRun.addActionListener(al -> {
                runClicked = true;
                saveConfig(contents);
                settingsDialog.dispose();
            });

            settingsDialog.setVisible(true);
        });
    }

    private static void updateSelectedJavaVersionLabel(SettingsDialog contents) {
        final String baseMinText = String.format(
            contents.translations.getString(TranslationsBundle.KEY_MIN_MOD_JAVA),
            27);
        final Object selectedObj = contents.comboJavaExecutable.getSelectedItem();
        final String selectedPath = selectedObj != null ? selectedObj.toString() : "";
        if (selectedPath.isEmpty()) {
            contents.labelMinJavaVer.setText(baseMinText);
            return;
        }
        contents.labelMinJavaVer.setText(
            baseMinText
                + " | "
                + String.format(
                    contents.translations.getString(TranslationsBundle.KEY_SELECTED_JAVA_VERSION),
                    "..."));
        final Thread probeThread = new Thread(() -> {
            final String detected = Relauncher.probeJavaVersionString(selectedPath);
            final String display = detected != null ? detected
                : contents.translations.getString(TranslationsBundle.KEY_SELECTED_JAVA_UNKNOWN);
            SwingUtilities.invokeLater(() -> {
                final Object currentObj = contents.comboJavaExecutable.getSelectedItem();
                final String currentPath = currentObj != null ? currentObj.toString() : "";
                if (selectedPath.equals(currentPath)) {
                    contents.labelMinJavaVer.setText(
                        baseMinText
                            + " | "
                            + String.format(
                                contents.translations.getString(TranslationsBundle.KEY_SELECTED_JAVA_VERSION),
                                display));
                }
            });
        }, "Lwjgl3ify Java version probe");
        probeThread.setDaemon(true);
        probeThread.start();
    }

    private static void populateCachedJavaInstalls(SettingsDialog contents) {
        final DefaultComboBoxModel<String> model = (DefaultComboBoxModel<String>) contents.comboJavaExecutable
            .getModel();
        final String oldSelection = Objects.toString(model.getSelectedItem(), null);
        final List<Path> cachedValid = JvmLocator.filterCachedJavaInstalls(comboToList(model));
        if (cachedValid.isEmpty()) {
            return;
        }
        model.removeAllElements();
        boolean matched = false;
        for (final Path p : cachedValid) {
            final String pString = p.toString();
            model.addElement(pString);
            if (oldSelection != null && pString.equals(oldSelection)) {
                model.setSelectedItem(pString);
                matched = true;
            }
        }
        if (!matched && model.getSize() > 0) {
            model.setSelectedItem(model.getElementAt(0));
        }
    }

    private static void refreshJavaInstallsAsync(SettingsDialog contents, boolean saveAfter) {
        final DefaultComboBoxModel<String> model = (DefaultComboBoxModel<String>) contents.comboJavaExecutable
            .getModel();
        final List<String> currentList = comboToList(model);
        final String initialSelection = Objects.toString(model.getSelectedItem(), null);
        contents.buttonRefreshJavas.setEnabled(false);
        final Thread scanThread = new Thread(() -> {
            final List<Path> validInstalls = JvmLocator.detectJavaInstalls(currentList);
            SwingUtilities.invokeLater(() -> {
                try {
                    if (!contents.rootPanel.isDisplayable()) {
                        return;
                    }
                    final DefaultComboBoxModel<String> liveModel = (DefaultComboBoxModel<String>) contents.comboJavaExecutable
                        .getModel();
                    final String liveSelection = Objects.toString(liveModel.getSelectedItem(), null);
                    liveModel.removeAllElements();
                    boolean matched = false;
                    for (final Path p : validInstalls) {
                        final String pString = p.toString();
                        liveModel.addElement(pString);
                        if (liveSelection != null && pString.equals(liveSelection)) {
                            liveModel.setSelectedItem(pString);
                            matched = true;
                        }
                    }
                    if (!matched && liveSelection != null && !liveSelection.isEmpty()
                        && !Objects.equals(liveSelection, initialSelection)
                        && new File(liveSelection).isFile()) {
                        liveModel.addElement(liveSelection);
                        liveModel.setSelectedItem(liveSelection);
                        matched = true;
                    }
                    if (!matched && liveModel.getSize() > 0) {
                        liveModel.setSelectedItem(liveModel.getElementAt(0));
                    }
                    if (saveAfter) {
                        updateSelectedJavaVersionLabel(contents);
                    }
                } finally {
                    contents.buttonRefreshJavas.setEnabled(true);
                }
            });
        }, "Lwjgl3ify JVM scan");
        scanThread.setDaemon(true);
        scanThread.start();
    }

    private static <T> List<T> comboToList(ComboBoxModel<T> model) {
        final List<T> out = new ArrayList<>(model.getSize());
        for (int i = 0; i < model.getSize(); i++) {
            out.add(model.getElementAt(i));
        }
        return out;
    }

    private void saveConfig(SettingsDialog contents) {
        final RelauncherConfig.ConfigObject initCfg = RelauncherConfig.config;
        initCfg.javaInstallationsCache = comboToList(contents.comboJavaExecutable.getModel()).toArray(new String[0]);
        initCfg.javaInstallation = contents.comboJavaExecutable.getSelectedIndex();
        final String enteredMavenPath = contents.optMavenDownloadPath.getText()
            .trim();
        final String defaultMavenPath = relauncher.defaultMavenDownloadPath()
            .toAbsolutePath()
            .toString();
        initCfg.mavenDownloadPath = enteredMavenPath.isEmpty() || enteredMavenPath.equals(defaultMavenPath) ? ""
            : enteredMavenPath;
        initCfg.minMemoryMB = contents.optMinMemory.getValue();
        initCfg.maxMemoryMB = contents.optMaxMemory.getValue();
        initCfg.garbageCollector = (RelauncherConfig.GCOption) contents.optGC.getSelectedItem();
        initCfg.setCustomOptionsFromQuotedString(
            contents.optCustom.getText()
                .replace("\r\n", "\n"));
        initCfg.forwardLogs = contents.optForwardLogs.isSelected();
        initCfg.showConsole = contents.optShowConsole.isSelected();
        initCfg.allowDebugger = contents.optDebugAgent.isSelected();
        initCfg.waitForDebugger = contents.optDebugSuspend.isSelected();
        initCfg.mixinDebug = contents.optMixinDebug.isSelected();
        initCfg.mixinDebugExport = contents.optMixinExport.isSelected();
        initCfg.mixinDebugCount = contents.optMixinCount.isSelected();
        initCfg.fmlDebugAts = contents.optFmlDebugAts.isSelected();
        initCfg.rfbDumpClasses = contents.optRfbDumpClasses.isSelected();
        initCfg.rfbDumpPerTransformer = contents.optRfbDumpTransformers.isSelected();
        initCfg.hideSettingsOnLaunch = contents.optHideOnFutureLaunches.isSelected();
        RelauncherConfig.save();
    }

    public static class GCComboModel extends DefaultComboBoxModel<RelauncherConfig.GCOption> {

        public GCComboModel() {
            super(RelauncherConfig.GCOption.values());
        }
    }
}
