/* Delete this line when using as command line script
#!/usr/bin/env -S java -ea -classpath .jam-classes --source 23
/*
 * The #! command in this file specifies -classpath .jam-classes
 * because it uses classes bootstrapped by the ./setup script.
 * A Java build script using a prebuilt Jam library should use a line like:
 *
 * #!/usr/bin/env -S java -classpath <path of Jam jar> --source 23
 */

/**
 * The build project for Jam.
 *
 * @author gilesjb
 */
public interface JamProject extends JavaProject {

    default String version() {
        return "0.9.6";
    }

    default Fileset mainSources() {
        return sourceFiles("main/**.java");
    }

    default Fileset mainClasses() {
        return javac("classes/main", mainSources(),
                "--release", "17");
    }

    default Fileset testSources() {
        return sourceFiles("test/**.java");
    }

    default Fileset testClasses() {
        return javac("classes/test", testSources(),
                "-cp", classpath(mainClasses(), jUnitLib()));
    }

    default Fileset tests() {
        Fileset agent = resolve("org.jacoco:org.jacoco.agent:0.8.13#runtime");
        return junit("tests/report",
                "-javaagent:" + agent + "=destfile=" + buildPath("tests/report") + "/jacoco.exec",
                "--scan-classpath", classpath(testClasses()),
                "-cp", classpath(testClasses(), testSources(), mainClasses()));
    }

    default File coverageReport() {
        String report = buildPath("tests/coverage");
        java("-jar", resolve("org.jacoco:org.jacoco.cli:0.8.13#nodeps").toString(),
                "report", tests().file("jacoco.exec").getPath(),
                "--classfiles", classpath(mainClasses()),
                "--sourcefiles", classpath(mainSources()),
                "--html", report);
        return new File(report + "/index.html");
    }

    default Fileset docs() {
        return javadoc("docs",
                "-sourcepath", classpath(mainSources()),
                "-subpackages", "",
                "-quiet",
                "-notimestamp");
    }

    default File jarfile() {
        return jar("jam.jar", mainClasses(), mainSources());
    }

    default File build() {
        tests();
        docs();
        return jarfile();
    }

    default String releasePath() {
        return "release/org/copalis/jam/" + version();
    }

    default String releaseArtifact(String type) {
        return releasePath() + "/jam-" + version() + type;
    }

    default File sign(File file) {
        exec("sh", "-c", "shasum " + file.toString() + " | awk '{print $1}' > " + file.toString() + ".sha1");
        exec("sh", "-c", "md5 -q " + file.toString() + " > " + file.toString() + ".md5");
        File asc;
        while (!(asc = new File(file.toString() + ".asc")).exists()) {
            exec("gpg", "--armor", "--detach-sign", "--batch", file.toString());
        }
        return asc;
    }

    default ProcessBuilder inBuildDir(String path) {
        return new ProcessBuilder().inheritIO().directory(new File(buildPath(path)));
    }

    // This requires entering the PGP passphrase
    default Fileset releaseArtifacts() {
        buildPath(releasePath());
        sign(jar(releaseArtifact(".jar"), mainClasses(), mainSources()));
        sign(jar(releaseArtifact("-sources.jar"), mainSources()));
        sign(jar(releaseArtifact("-javadoc.jar"), docs()));
        sign(write(releaseArtifact(".pom"), read("release/pom.xml").replace("{version}", version())));
        exec(inBuildDir("release"), "zip", "-r", "bundle.zip", "org/");
        return builtFiles("release/bundle.zip");
    }

    default void browse(java.net.URI uri) throws Exception {
        java.awt.Desktop.getDesktop().browse(uri);
    }

    default void publish() throws Exception {
        System.out.println("Upload bundle zip from: " + releaseArtifacts());
        browse(new java.net.URI("https://central.sonatype.com/publishing/deployments"));
    }

    default void viewTestCoverage() throws Exception {
        browse(coverageReport().toURI());
    }

    default void viewDocs() throws Exception {
        browse(docs().file("index.html").toURI());
    }

    static void main(String[] args) {
        Project.run(JamProject.class, JamProject::build, args);
    }
}
