#!/usr/bin/env -S kotlin -Xjvm-default=all -cp ../../build/jam.jar

//@file:DependsOn("org.copalis:jam:0.9.5")

/*
 * A two-stage LLM pipeline that turns a folder of technical notes into a short digest.
 *
 *   1. Each Markdown file in src/docs/ is summarized by a local LLM, and each summary
 *      is written to build/summaries/.
 *   2. The summaries are combined, and the LLM condenses them into build/digest.md.
 *
 * The prompts for both stages are plain text files in src/prompts/. The placeholders
 * {{document}} and {{summaries}} are replaced with the text being processed.
 *
 * Requirements: Kotlin, and Ollama (https://ollama.com) with the model named in model().
 * Run it with:  ./llm-pipeline.main.kts
 *
 * What makes this different from an ordinary script is the Jam library it runs on.
 * Jam remembers the result of every function call below, saves those results between
 * runs, and also notes which files each call read. On the next run, a call is repeated
 * only if one of those files has changed; otherwise its saved result is reused. So:
 *
 *   - Running the script twice in a row makes no LLM calls the second time.
 *   - Editing one note re-runs only that note's summary, and then the digest.
 *   - Editing prompts/digest.txt re-runs only the final digest call.
 *   - Editing prompts/summarize.txt re-runs every summary, and then the digest.
 *   - Editing this script discards all saved results, and everything runs again.
 *
 * Jam decides whether a file has changed from its modification time, so saving a
 * file without changing its text still counts as a change.
 *
 * The output shows each call as it happens: [compute] for a first run, [refresh] for
 * a re-run because an input changed, and [current] for a saved result that was reused.
 */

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
