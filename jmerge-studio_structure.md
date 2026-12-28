# Project Structure: jmerge-studio

```text
jmerge-studio/
├── scripts/
│   ├── run.bat
│   ├── run.sh
│   └── settings-public.xml
├── src/
│   ├── assembly/
│   │   └── dist.xml
│   └── main/
│       └── java/
│           └── com/
│               └── jmerge/
│                   ├── core/
│                   │   ├── DiffEngine.java
│                   │   ├── FolderSyncEngine.java
│                   │   ├── LinePreProcessor.java
│                   │   └── SyncLinkManager.java
│                   ├── integrations/
│                   │   ├── DatabaseManager.java
│                   │   ├── ScmClient.java
│                   │   └── WinExplorerIntegrator.java
│                   ├── parsers/
│                   │   ├── BinaryParser.java
│                   │   ├── DocumentParser.java
│                   │   └── ImageParser.java
│                   ├── reports/
│                   │   └── ReportExporter.java
│                   ├── ui/
│                   │   ├── dialogs/
│                   │   │   ├── IgnoreFoldersDialog.java
│                   │   │   ├── QueueDialog.java
│                   │   │   ├── RegexPresetDialog.java
│                   │   │   └── ScmDialog.java
│                   │   ├── DiffEditorView.java
│                   │   ├── FolderCompareView.java
│                   │   ├── LinkingCanvas.java
│                   │   ├── MainWindow.java
│                   │   ├── MediaCompareView.java
│                   │   ├── OverviewStrip.java
│                   │   └── RibbonBar.java
│                   └── MainApp.java
├── build.bat
├── jmerge_studio.db
├── pom.xml
└── run-dev.bat
```

**Ringkasan:** 13 folder, 31 file disertakan.
