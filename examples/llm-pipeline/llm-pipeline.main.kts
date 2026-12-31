#!/usr/bin/env -S kotlin -Xjvm-default=all -cp ../../build/jam.jar

//@file:DependsOn("org.copalis:jam:0.9.5")

interface LlmPipeline : FileProject {

    fun model() = "gemma4:12b-mlx"

    fun documents() = sourceFiles("docs/*.md")

    fun summarizeDoc(doc: File): File {
        val summary = runOllama(read("prompts/summarize.txt").replace("{{document}}", doc.readText()))
        return write("summaries/${doc.nameWithoutExtension}.summary.md", "## ${doc.name}\n\n$summary\n")
    }

    fun summaries(): List<File> {
        return documents().map { doc -> summarizeDoc(doc) }
    }

    // The main build target
    fun digest(): File {
        val allSummaries = summaries().joinToString("\n---\n") { it.readText() }
        val synthesis = runOllama(read("prompts/digest.txt").replace("{{summaries}}", allSummaries))
        return write("digest.md", "# Executive Digest\n\n$synthesis\n")
    }

    fun runOllama(prompt: String): String {
        val process = ProcessBuilder("ollama", "run", "--think=false", model(), prompt)
                .redirectError(ProcessBuilder.Redirect.INHERIT)
                .start()
        process.outputStream.close()
        val output = process.inputStream.bufferedReader().readText().trim()
        check(process.waitFor() == 0) { "ollama exited with ${process.exitValue()}" }
        return output
    }
}

Project.run(LlmPipeline::class.java, LlmPipeline::digest, args)
