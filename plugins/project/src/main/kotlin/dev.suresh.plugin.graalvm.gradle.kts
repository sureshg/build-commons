@file:Suppress("UnstableApiUsage")

import common.*
import common.Platform
import me.saket.bytesize.*

plugins {
  application
  org.graalvm.buildtools.native
}

val muslEnabled = gradleBooleanProp("musl")
val quickBuildEnabled = gradleBooleanProp("quick")
val agentEnabled = gradleBooleanProp("agent")
val monitoringEnabled = gradleBooleanProp("monitoring")
val sizeOptEnabled = gradleBooleanProp("sizeOpt")

// val semverExtn = extensions.getByType<SemverExtension>()

graalvmNative {
  binaries.all {
    imageName = project.name
    useFatJar = false
    sharedLibrary = false
    verbose = debugEnabled
    quickBuild = quickBuildEnabled
    richOutput = true
    buildArgs = buildList {
      add("--enable-preview")
      add("--enable-native-access=ALL-UNNAMED")
      add("--future-defaults=all")
      add(if (sizeOptEnabled.get()) "-Os" else "-O3")

      // add("-Werror")
      // add("-H:+StrictRuntimeJavaOptions")
      // add("-H:+RuntimeClassLoading")
      // add("-H:+GraalJITCompileAtRuntime")
      // add("-H:+AddAllCharsets")
      // add("-H:+IncludeAllLocales")
      // add("-H:+IncludeAllTimeZones")
      // add("--features=graal.aot.RuntimeFeature")
      // add("--initialize-at-build-time=kotlinx,kotlin,org.slf4j")
      // add("-EBUILD_NUMBER=${project.version}")
      // add("-ECOMMIT_HASH=${semverExtn.commits.get().first().hash}")

      if (monitoringEnabled.get()) {
        val monOpts = buildString {
          append("heapdump,jfr,jvmstat,threaddump,nmt")
          if (Platform.isUnix) {
            append(",jcmd")
          }
        }
        add("--enable-monitoring=$monOpts")
      }

      if (Platform.isLinux) {
        when {
          muslEnabled.get() -> {
            add("--static")
            add("--libc=musl")
            // add("-H:CCompilerOption=-Wl,-z,stack-size=2097152")
          }
          else -> add("--static-nolibc")
        }
      }

      // On CI, rely on GraalVM 25.7+ default CPU targets (haswell, armv8.1-a+aes, apple-m1).
      if (!GithubAction.isEnabled) {
        add("-march=native")
      }

      if (debugEnabled) {
        add("-H:+UnlockExperimentalVMOptions")
        add("-H:+ReportExceptionStackTraces")
        add("-H:+TraceNativeToolUsage")
        add("-H:+TraceSecurityServices")
        // add("--debug-attach")
      }
      // https://www.graalvm.org/latest/reference-manual/native-image/overview/Options/
    }

    // resources {
    //   autodetection {
    //     enabled = false
    //     restrictToProjectDependencies = true
    //   }
    // }

    jvmArgs = defaultJvmArgs
    systemProperties = mapOf("java.awt.headless" to "false")
    javaLauncher = javaToolchains.launcherFor { configureJvmToolchain(project) }
  }

  agent {
    defaultMode = "standard"
    enabled = agentEnabled
    metadataCopy {
      inputTaskNames.add("run") // Tasks previously executed with the agent attached (test).
      outputDirectories.add("src/main/resources/META-INF/native-image")
      mergeWithExisting = true
    }
  }

  metadataRepository { enabled = true }
  toolchainDetection = true
}

tasks {
  val archiveTgz =
      register<Tar>("archiveTgz") {
        archiveFileName = niArchiveName
        compression = Compression.GZIP
        destinationDirectory = project.layout.buildDirectory
        from(nativeCompile.map { it.outputFile })
        // archiveExtension = "tar.gz"
        // mustRunAfter(nativeCompile)
        doLast {
          // Set the output for the GitHub native-build action.
          with(GithubAction) {
            setOutput("version", project.version)
            setOutput("native_image_name", archiveFileName.get())
            setOutput("native_image_path", archiveFile.get().asFile.absolutePath)
          }

          val binFile = archiveFile.get().asFile
          logger.lifecycle(
              "Native Image Archive: ${binFile.absolutePath} (${binFile.length().decimalBytes})",
          )
        }
      }

  nativeCompile { finalizedBy(archiveTgz) }
  // shadowJar { mergeServiceFiles() }
}

val niArchiveName
  get() = buildString {
    append(project.name)
    append("-")
    append(project.version)
    append("-")
    if (muslEnabled.get()) {
      append("static-")
    }
    append(Platform.currentOS.id)
    append("-")
    append(Platform.currentArch.isa)
    append(".tar.gz")
  }

dependencies { compileOnly(libs.graal.sdk) }
