// Set a custom default uncaught exception handler at initialization to suppress non-fatal KSP/IntelliJ NullPointerExceptions
// thrown asynchronously on Swing/AWT event dispatch threads while letting other critical errors pass normally.
val originalHandler = Thread.getDefaultUncaughtExceptionHandler()
Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
    val isKspAwtError = thread.name.contains("AWT-EventQueue") && 
        throwable.stackTrace.any { 
            it.className.contains("ksp.com.intellij") || 
            it.className.contains("BinaryFileTypeDecompilers") ||
            it.className.contains("FileDocumentManager")
        }
    
    if (!isKspAwtError) {
        if (originalHandler != null) {
            originalHandler.uncaughtException(thread, throwable)
        } else {
            System.err.println("Exception in thread \"${thread.name}\" ${throwable.javaClass.name}: ${throwable.message}")
            throwable.printStackTrace(System.err)
        }
    }
}

pluginManagement {
  repositories {
    google {
      content {
        includeGroupByRegex("com\\.android.*")
        includeGroupByRegex("com\\.google.*")
        includeGroupByRegex("androidx.*")
      }
    }
    mavenCentral()
    gradlePluginPortal()
  }
}

plugins { id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0" }

dependencyResolutionManagement {
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    google()
    mavenCentral()
  }
}

rootProject.name = "Music Player"

include(":app")
