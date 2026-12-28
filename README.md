# JMerge Studio

**JMerge Studio** is a portable desktop file and folder comparison and merge (*diff & merge*) application built with **Java 21 LTS**, **Apache Maven 3.9+**, and **Swing + FlatLaf**. The final output is packaged as a **portable `.zip` bundle** containing `app.jar`, launcher scripts (`run.bat` / `run.sh`), and a *custom minimal* `jre/` generated via `jlink`.

---

## Key Features

* **New Session Start Screen:** On launch, choose a comparison mode (*Folder Compare*, *Two-Way File*, *Three-Way Merge*, *Media / Binary*, *Queue*, or *Git / SCM*) before creating a session tab. Every tab includes a close button (`×`), and closing all tabs automatically returns to the *New Session* screen.
* **Two-Way Diff & Three-Way Merge (`DiffEditorView`):**
  * Code editor powered by `RSyntaxTextArea` with *syntax highlighting*, **Dark / Light** themes (FlatLaf), and *inline character-level diff*.
  * **Side-by-Side Align Mode** with blank *void filler* lines (no visible marker text) and 1:1 *synchronized scrolling* (automatically stripped when saving files or copying blocks).
  * **Paste / Ctrl+V in Source & Target** in *Two-Way* mode, plus **Copy** and **Save** buttons (`Ctrl + S` shortcut) on the *Target* panel with a save confirmation dialog.
  * **True Three-Way Auto-Merge** with `diff3` conflict markers (`<<<<<<< LEFT`, `||||||| BASE`, `=======`, `>>>>>>> RIGHT`).
  * **Linking Canvas (`LinkingCanvas`) & Overview Strip (`OverviewStrip`):** Bezier curves rendered from actual `modelToView2D(...)` coordinates with *hover* buttons (`→` / `←`) to copy blocks, and click/*drag* navigation to jump directly to changes.
  * **Filters & Sync Links:** Supports *Ignore Whitespace*, *Ignore Blank Lines*, *Case-Insensitive*, **Regex Presets** persisted in SQLite, and manual anchor points (*Sync Links*).
* **Folder & Archive Compare (`FolderCompareView`):**
  * Recursive local folder scanning, `.gitignore` support, `IgnoreFoldersDialog`, and virtual archive reading (`.zip`, `.tar`, `.tar.gz`/`.tgz`, `.tar.bz2`/`.tbz2`, `.tar.xz`/`.txz`).
  * One-way synchronization (*Source → Target*), *split-view* file preview below the table, and *double-click* to open a new file comparison tab.
* **Media, Binary & Documents:**
  * **Images (`ImageParser`):** *Pixel-by-pixel* comparison, display modes (*Overlay*, *Diff Mask*, *Blend*, *Side-by-Side*), opacity & tolerance *sliders*, zoom, and diff region navigation.
  * **Binary (`BinaryParser`):** *Slice*-based *hex dump* (`readNBytes` / `FileChannel`) with *byte-level* comparison and `SHA-256` checksum.
  * **Documents (`DocumentParser`):** Automatic text extraction for `.docx`, `.doc`, `.xlsx`, `.xls`, `.pdf`, `.odt`, with Apache Tika fallback.
* **Git / SCM Integration (`ScmClient`):**
  * *Shallow clone* of remote Git URLs (`git clone --depth 1 --single-branch -c core.longpaths=true`) into a temporary folder `<app_root>/temp/g_xxxx` (falling back to the OS temp directory if *read-only*).
  * Clears *read-only* attributes when deleting temporary folders and automatically cleans up temp directories older than `24 hours` at *startup*.
  * Remote Git URLs are treated as **Source / Left (*read-only*)**; sync buttons are automatically disabled. Authentication uses **Git Credential Manager (GCM)** / OS SSH agent (no passwords or PATs stored in SQLite).
* **SQLite Database (`DatabaseManager`):** Persists 4 local tables (`session_history`, `regex_presets`, `app_settings`, and `comparison_queue`) with WAL mode and `foreign_keys = ON`.
* **Windows 11 Explorer Integration (`WinExplorerIntegrator`):** Registers right-click context menu entries *Compare with JMerge Studio* and *Queue for Comparison* under `HKEY_CURRENT_USER\Software\Classes` (no Administrator privileges required).
* **Report Exporting (`ReportExporter`):** Exports standalone reports in **HTML**, interactive **HTML Slideshow**, **XML**, standard **UNIX/Unified diff**, and HTML/XML folder reports.

---

## Tech Stack & Core Dependencies

* **Runtime & Build:** Java 21 LTS (Eclipse Temurin), Apache Maven 3.9+
* **UI:** Swing + FlatLaf (`flatlaf`, `flatlaf-extras`), `RSyntaxTextArea` `3.5.4`
* **CLI & Diff:** Picocli `4.7.6`, `java-diff-utils` `4.15`
* **Document & Archive Parsers:** Apache POI `5.3.0`, Apache PDFBox `3.0.3`, ODFDOM `0.12.0`, Apache Tika `3.0.0`, Commons Compress `1.27.1`
* **Database:** `sqlite-jdbc` `3.47.1.0`

---

## Why Swing + FlatLaf (Instead of JavaFX)?

1. **Clean Fat JAR Compatibility:** Swing is built into the JDK and FlatLaf runs cleanly on the standard *classpath* without `--module-path` (JPMS) conflicts or cross-OS native *binary* issues.
2. **JDK 21 LTS Baseline:** Avoids strict OpenJFX module version locking when newer JavaFX branches require newer JDKs.
3. **Smaller `jlink` Footprint:** No need to bundle extra OpenJFX graphics modules inside the `jre/` distribution.
4. **Code Editor Integration:** Components like `RSyntaxTextArea` integrate natively with Swing without *scene graph* overhead or `SwingNode`/`JFXPanel` focus bugs.

---

## Project Structure

```text
jmerge-studio/
├── pom.xml                        # Enforcer, Shade (Fat JAR), jlink, Assembly (ZIP)
├── build.bat                      # Isolated JDK 21 + Maven 3.9+ build script
├── run-dev.bat                    # Quick run from target/ (java.exe)
├── scripts/
│   ├── run.bat                    # Portable Windows launcher (CRLF, javaw.exe)
│   ├── run.sh                     # Linux/macOS launcher (LF, chmod +x)
│   └── settings-public.xml        # (Optional) empty <settings/> for mirror isolation
├── src/
│   ├── assembly/
│   │   └── dist.xml               # Final ZIP assembly descriptor
│   └── main/
│       ├── java/com/jmerge/
│       │   ├── MainApp.java                     # Entry point, CLI parser (picocli), FlatLaf
│       │   ├── core/
│       │   │   ├── DiffEngine.java              # Two-Way & Three-Way diff, auto-merge, inline diff
│       │   │   ├── SyncLinkManager.java         # Manual Synchronization Links manager
│       │   │   ├── LinePreProcessor.java        # Whitespace, CRLF/LF, case, Regex filters
│       │   │   └── FolderSyncEngine.java        # Recursive scan, virtual archives, one-way sync
│       │   ├── parsers/
│       │   │   ├── DocumentParser.java          # Text extraction for .docx, .doc, .xlsx, .xls, .pdf, .odt
│       │   │   ├── ImageParser.java             # Pixel-by-pixel diff & overlay rendering
│       │   │   └── BinaryParser.java            # Byte-level reading, hex dump & SHA-256
│       │   ├── ui/
│       │   │   ├── MainWindow.java              # Main window, New Session, session tabs, Dark/Light theme
│       │   │   ├── RibbonBar.java               # Modern Ribbon-style toolbar
│       │   │   ├── DiffEditorView.java          # 2-panel & 3-panel editor, Ctrl+S, Paste/Copy
│       │   │   ├── LinkingCanvas.java           # Bezier curve canvas + hover copy buttons
│       │   │   ├── OverviewStrip.java           # Overview map + click/drag-to-jump
│       │   │   ├── FolderCompareView.java       # Folder hierarchy table & split-view preview
│       │   │   ├── MediaCompareView.java        # Image Diff & Binary Hex view
│       │   │   └── dialogs/                     # IgnoreFoldersDialog, QueueDialog, ScmDialog, RegexPresetDialog
│       │   ├── integrations/
│       │   │   ├── DatabaseManager.java         # SQLite (4 tables)
│       │   │   ├── ScmClient.java               # Git, SVN, Perforce, Mercurial, TFS + shallow clone
│       │   │   └── WinExplorerIntegrator.java   # HKCU context menu registration via reg.exe
│       │   └── reports/
│       │       └── ReportExporter.java          # HTML, HTML Slideshow, XML, UNIX diff export
│       └── resources/                           # Config, properties, icons, assets
└── target/                                      # [Generated]
    ├── app.jar                                  # Single Fat/Uber JAR
    ├── jre/                                     # Custom minimal JRE from jlink
    └── jmerge-studio-<ver>-<os>.zip             # Ready-to-extract portable distribution
```

---

## Build & Run (Isolated & Safe for Legacy Java 7 Projects)

This project **never** modifies global `JAVA_HOME`, `PATH`, or `JAVA_TOOL_OPTIONS` environment variables on your OS.

1. **Prerequisites:**
   * JDK 21 LTS (Eclipse Temurin) including both `bin\` and `jmods\`.
   * Apache Maven 3.9+.
2. **Configure `build.bat`:**
   Update the paths in `build.bat`:

   ```bat
   set "JAVA_HOME=C:\path\to\jdk-21"
   set "MAVEN_HOME=C:\path\to\apache-maven-3.9.x"
   ```

   *(The script automatically clears `JAVA_TOOL_OPTIONS` and `_JAVA_OPTIONS` within its `setlocal ... endlocal` session. If a local mirror/proxy blocks Maven Central, add `-s scripts\settings-public.xml -Dmaven.repo.local=.m2-repo`.)*
3. **Run the Build:**

   ```bat
   build.bat
   ```

4. **Launch the Application:**
   * **Dev Mode (console error logging):** Run `run-dev.bat`.
   * **Portable Mode (distribution):** Extract `target\jmerge-studio-<ver>-<os>.zip`, then run `run.bat` (Windows) or `./run.sh` (Linux/macOS).

---

## Command Line Arguments (CLI)

| Argument | Description |
| :--- | :--- |
| `--diff <L> <R>` | Open a *Two-Way Diff* session between files `L` and `R`. |
| `--merge <L> <BASE> <R> -o <OUT>` | Open a *Three-Way Merge* session with optional output path `<OUT>`. |
| `--folder <SRC> <DST>` | Open a *Folder Compare* session (supports `.zip`/`.tar` archives and remote Git URLs in the `SRC` slot). |
| `--queue <PATH>` | Add a path to the comparison queue. |
| `--open-or-pair <PATH>` | Open a file or pair it with an item in the queue. |
| `--register-explorer` | Register Windows right-click context menu (`HKCU\Software\Classes`). |
| `--unregister-explorer` | Remove Windows right-click context menu. |
| `[L R]` or `[L BASE R]` | Positional arguments to open a *diff* or *merge* session directly. |
````[cite: 1, 2, 3, 4, 5, 6]