#!/usr/bin/env -S kotlin -Xjvm-default=all
/*
 * Kotlin version of the Jam build script (see src/scripts/JamProject.java).
 * The .main.kts extension lets this run as an executable script,
 * and the DependsOn annotation downloads the Jam library from Maven Central.
 */
 
@file:DependsOn("org.copalis:jam:0.9.5")

interface JamProject : JavaProject {

    fun version() = "0.9.6"

    fun mainSources() = sourceFiles("main/**.java")

    fun mainClasses() = javac("classes/main", mainSources(), "--release", "17")

    fun testSources() = sourceFiles("test/**.java")

    fun testClasses() = javac("classes/test", testSources(),
            "-cp", classpath(mainClasses(), jUnitLib()))

    fun tests(): Fileset {
        val agent = resolve("org.jacoco:org.jacoco.agent:0.8.13#runtime")
        return junit("tests/report",
                "-javaagent:$agent=destfile=${buildPath("tests/report")}/jacoco.exec",
                "--scan-classpath", classpath(testClasses()),
                "-cp", classpath(testClasses(), testSources(), mainClasses()))
    }

    fun coverageReport(): File {
        val report = buildPath("tests/coverage")
        java("-jar", resolve("org.jacoco:org.jacoco.cli:0.8.13#nodeps").toString(),
                "report", tests().file("jacoco.exec").path,
                "--classfiles", classpath(mainClasses()),
                "--sourcefiles", classpath(mainSources()),
                "--html", report)
        return File("$report/index.html")
    }

    fun docs() = javadoc("docs",
            "-sourcepath", classpath(mainSources()),
            "-subpackages", "",
            "-quiet",
            "-notimestamp")

    fun jarfile() = jar("jam.jar", mainClasses(), mainSources())

    fun build(): File {
        tests()
        docs()
        return jarfile()
    }

    fun releasePath() = "release/org/copalis/jam/${version()}"

    fun releaseArtifact(type: String) = "${releasePath()}/jam-${version()}$type"

    fun sign(file: File): File {
        exec("sh", "-c", "shasum $file | awk '{print \$1}' > $file.sha1")
        exec("sh", "-c", "md5 -q $file > $file.md5")
        val asc = File("$file.asc")
        while (!asc.exists()) {
            exec("gpg", "--armor", "--detach-sign", "--batch", file.toString())
        }
        return asc
    }

    fun inBuildDir(path: String): ProcessBuilder =
            ProcessBuilder().inheritIO().directory(File(buildPath(path)))

    // This requires entering the PGP passphrase
    fun releaseArtifacts(): Fileset {
        buildPath(releasePath())
        sign(jar(releaseArtifact(".jar"), mainClasses(), mainSources()))
        sign(jar(releaseArtifact("-sources.jar"), mainSources()))
        sign(jar(releaseArtifact("-javadoc.jar"), docs()))
        sign(write(releaseArtifact(".pom"), read("release/pom.xml").replace("{version}", version())))
        exec(inBuildDir("release"), "zip", "-r", "bundle.zip", "org/")
        return builtFiles("release/bundle.zip")
    }

    fun browse(uri: java.net.URI) {
        java.awt.Desktop.getDesktop().browse(uri)
    }

    fun publish() {
        println("Upload bundle zip from: ${releaseArtifacts()}")
        browse(java.net.URI("https://central.sonatype.com/publishing/deployments"))
    }

    fun viewTestCoverage() {
        browse(coverageReport().toURI())
    }

    fun viewDocs() {
        browse(docs().file("index.html").toURI())
    }
}

Project.run(JamProject::class.java, JamProject::build, args)
