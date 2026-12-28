package org.copalis.jam.cli;

import java.io.Console;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.lang.reflect.UndeclaredThrowableException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.copalis.jam.memo.Invocation;
import org.copalis.jam.memo.Memorizer;
import org.copalis.jam.memo.Mutable;
import org.copalis.jam.memo.Observer;
import org.copalis.jam.memo.Result;

/**
 * A build process command-line argument parser and controller.
 *
 * The controller is constructed with a reference to a project interface
 * which defines the build targets and logic.
 * <p>
 * When the controller is constructed it uses {@link Memorizer} to create a memoized instance of the project interface
 * and registers itself as an observer so that it can intercept and log all method calls.
 *
 * <h2>Targets</h2>
 * A method is exposed as a <i>build target</i> if it has 0 parameters.
 * For example, the method
 * <pre>
 * {@code default File jarFile() { ... }}
 * </pre>
 * defines a build target called {@code jarFile}.
 * <p>
 * Build targets, and they methods they call, should generally be idempotent and return a reference to
 * files they retrieve or create.
 * Return values which implement the {@link org.copalis.jam.memo.Mutable} interface allow for file modification
 * to be detected and enable incremental builds.
 * <p>
 * Build targets with {@code void} return type are a special case;
 * they are not cached, and may be used for side-effects.
 * For example
 * <pre>
 * {@code default void clean() { ... }}
 * </pre>
 * <h2>Incremental builds</h2>
 * At the end of a build the state of the memoizer's cache is saved to a file called {@code .<project>.ser},
 * where {@code <project>} is the unqualified name of the project interface.
 * Subsequent builds load the previous build's cache and check for modifications to mutable dependencies
 * so that target executions only rebuild artifacts which are stale.

 *
 * @param <T> the project interface type
 * @see #executeBuild(Consumer, String[]) Command-line options
 * @see Memorizer Details of caching behavior
 * @author gilesjb
 */
public class BuildController<T> {

    private static final boolean colors = isTerminal();

    private static boolean isTerminal() {
        Console console = System.console();

        try {
            return Objects.nonNull(console) && console.getClass().getMethod("isTerminal").invoke(console) == Boolean.TRUE;
        } catch (Exception e) {
            return true;
        }
    }

    private static final String
        RESET =         "\033[0m",
        BOLD =          "\033[1m",
        ITALIC =        "\033[3m",
        RED_BRIGHT =    "\033[0;91m",
        GREEN =         "\033[0;32m",
        GREEN_BRIGHT =  "\033[0;92m",
        YELLOW =        "\033[0;33m",
        CYAN =          "\033[0;36m";

    record Call(Method method, List<Object> params) { }

    private final File cacheFile;
    private final Memorizer memo;
    private final Class<T> type;
    private final Set<Call> cached = new HashSet<>();
    private final PrintStream out = System.out;

    private final Observer observer = new Observer() {

        @Override public void startMethod(Status status, Method method, List<Object> params, Result cachedResult) {
            if (status != Observer.Status.CURRENT || cached.add(new Call(method, params))) {
                switch (status) {
                case CURRENT: color(GREEN); break;
                case COMPUTE: case EXECUTE: color(YELLOW); break;
                case REFRESH: color(CYAN); break;
                }
                print("[").print(status.name().toLowerCase());
                print(" ".repeat(7 - status.name().length()));
                print("]  ");
                color(RESET).printMethod(method.getName(), params);
                line();
            }

            calls++;
        }

        @Override public Object endMethod(Observer.Status status, Method method, List<Object> params, Object result) {
            calls--;
            if (result == BuildContext.REFERENCE)
                lastResult = new BuildContext(memo, cacheFile);
            else
                lastResult = result;
            return lastResult;
        }
    };

    private int calls = 0;
    private T object;
    private Object lastResult;

    /**
     * Creates a build controller instance
     * @param type the project interface
     */
    public BuildController(Class<T> type) {
        this.type = type;
        this.cacheFile = new File("." + type.getSimpleName() + ".ser");
        this.memo = new Memorizer(observer);
    }

    /**
     * Executes a build as specified by command-line arguments.
     * <p>
     * Depending on the command-line arguments supplied to this method,
     * either target methods on the project interface are executed
     * or information about the build or its status is displayed to the console.
     * <p>
     * Command-line arguments may be
     * <dl>
     * <dt>{@code --help}<dd>Prints help information
     * <dt>{@code --targets}<dd>Prints the names, return types, and cache status of the target methods
     * <dt>{@code --cache}<dd>Prints the contents of the memoizer cache
     * <dt>{@code --dependencies}<dd>Prints the cache status and dependencies of entries in the memoizer cache
     * <dt><i>target-name</i>...<dd>Executes the target methods with the specified names
     * </dl>
     * If no arguments are specified, {@code buildFn} is invoked.
     * <p>
     * If the working directory is not the build script's directory,
     * the build is run in a new process in the script's directory.
     *
     * @param buildFn a consumer that invokes the default build target
     * @param args the build's command line arguments.
     */
    public void executeBuild(Consumer<T> buildFn, String[] args) {
        ProcessHandle.Info info = ProcessHandle.current().info();
        String[] cmd = Stream.concat(Stream.of(info.command().orElse("")), info.arguments().stream().flatMap(Stream::of))
                .toArray(String[]::new);
        int idx = cmd.length - args.length - 1;
        Path script = Path.of(idx > 0 ? cmd[idx] : "").toAbsolutePath().normalize();

        if (Files.isRegularFile(script) && !script.getParent().equals(Path.of("").toAbsolutePath())) {
            cmd[idx] = script.getFileName().toString();
            color(ITALIC).print("Running in directory ").print(script.getParent()).color(RESET).line();
            try {
                System.exit(new ProcessBuilder(cmd).directory(script.getParent().toFile()).inheritIO().start().waitFor());
            } catch (IOException | InterruptedException e) {
                printStackTrace(e);
                System.exit(1);
            }
        }
        boolean found = Files.isRegularFile(script);
        build(buildFn, args, found ? cmd[idx] : "<script>",
                found && cacheFile.lastModified() < script.toFile().lastModified());
    }

    /**
     * Executes a build in the current process
     * @param buildFn a consumer that invokes the default build target
     * @param args the build's command line arguments
     * @param scriptName the name of the build script to show in usage information
     * @param scriptModified true if the build script is newer than the cache file, so the cache is discarded
     */
    private void build(Consumer<T> buildFn, String[] args, String scriptName, boolean scriptModified) {
        long start = System.currentTimeMillis();
        boolean exit = false;

        try {
            for (int opt = 0; opt < args.length && args[opt].startsWith("-"); opt++) {
                switch (args[opt]) {
                case "--cache":
                    load(scriptModified);
                    printCacheContents();
                    break;
                case "--targets":
                    load(scriptModified);
                    printBuildTargets(buildFn);
                    break;
                case "--dependencies":
                    load(scriptModified);
                    printDependencies();
                    break;
                default:
                    color(RED_BRIGHT).print("Illegal option: ").color(RESET).print(args[opt]).line();
                case "--help":
                    String path = "   " + scriptName;
                    print("Usage:").line();
                    print(path).print("                    Build the default target").line();
                    print(path).print(" ").color(ITALIC).print("<target-name>...").color(RESET).print("   Build specified target(s)").line();
                    print(path).print(" --targets          Print available build targets").line();
                    print(path).print(" --cache            Print cache contents").line();
                    print(path).print(" --dependencies     Print dependency graph of cache entries").line();
                    print(path).print(" --help             Print this help message").line();
                }
                exit = true;
            }

            if (!exit) {
                try {
                    if (args.length == 0) {
                        buildFn.accept(load(scriptModified));
                    } else {
                        for (String arg : args) {
                            type.getMethod(arg).invoke(load(scriptModified));
                        }
                    }
                    if (Objects.nonNull(lastResult)) {
                        color(BOLD).print("Result: ").printValue(lastResult);
                        line();
                    }
                } finally {
                    if (!memo.cacheEntries().isEmpty()) {
                        try (OutputStream out = new FileOutputStream(cacheFile)) {
                            memo.save(out);
                        }
                    } else if (cacheFile.exists()) {
                        cacheFile.delete();
                    }
                }
                color(GREEN_BRIGHT).print("COMPLETED");
            }
        } catch (InvocationTargetException | UndeclaredThrowableException e) {
            printStackTrace(e.getCause());
            color(RED_BRIGHT).print("FAILED");
        } catch (Exception e) {
            printStackTrace(e);
            color(RED_BRIGHT).print("FAILED");
        } finally {
            if (!exit) print(String.format(" in %dms", System.currentTimeMillis() - start)).color(RESET).line();
        }
    }

    private T load(boolean scriptModified) throws ClassNotFoundException, IOException {
        if (Objects.isNull(object)) {
            object = memo.instantiate(type);

            if (cacheFile.exists() && scriptModified) {
                print("Build script has been modified; Using new method cache.").line();
            } else if (cacheFile.exists()) {
                try (InputStream in = new FileInputStream(cacheFile)) {
                    memo.load(in);
                }
            }
        }

        return object;
    }

    private void printDependencies() {
        Map<Object, Result> sources = new IdentityHashMap<>();
        Map<Object, Integer> indices = new IdentityHashMap<>();
        print("Dependencies and status of entries in cache file ").print(cacheFile).line();
        int idx = 1;
        for (Result result : memo.cacheEntries()) {
            printResultDependencies(idx, result, sources, indices);
            sources.put(result.value(), result);
            indices.put(result.value(), idx++);
        }
    }

    private void printResultDependencies(int idx, Result result, Map<Object, Result> sources, Map<Object, Integer> indices) {
        print("[entry]  ").printResult(idx, result, result.value()).print("(");
        String comma = "";

        for (Object param : result.signature().params()) {
            print(comma).printResult(indices.getOrDefault(param, 0), sources.get(param), param);
            comma = ", ";
        }
        print(")");
        comma = " => ";
        for (Mutable dep : result.dependencies()) {
            print(comma).printResult(indices.getOrDefault(dep, 0), sources.get(dep), dep);
            comma = ", ";
        }
        line();
    }

    private BuildController<T> printResult(int idx, Result source, Object value) {
        if (Objects.nonNull(source)) {
            boolean stale = !memo.isResultCurrent(source);
            color(stale? CYAN : GREEN);
            print(idx).print(":").print(source.signature().name());
            if (stale) print("*");
            color(RESET);
        } else {
            print(value.getClass().getSimpleName());
        }
        return this;
    }

    private void printBuildTargets(Consumer<T> buildFn) {
        printTargets(type, new HashSet<>());
        try {
            buildFn.accept(
                    type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, (p, m, a) -> {
                        color(ITALIC).print("Default target: ").color(RESET, BOLD).print(m.getName()).line();
                        return null;
                    })));
        } catch (NullPointerException e) { } // thrown if buildFn has primitive return type
    }

    private void printCacheContents() {
        print("Contents of cache file ").print(cacheFile).line();
        memo.cacheEntries().forEach(result -> {
            printResultStatus(result);
            color(BOLD).printMethod(result.signature().name(), result.signature().params());
            color(RESET).print(" = ").printValue(result.value());
            line();
        });
    }

    private void printTargets(Class<?> t, Set<String> visited) {
        List<Method> targets = Stream.of(t.getDeclaredMethods())
                .filter(Method::isDefault)
                .filter(m -> m.getParameterCount() == 0 && !m.isSynthetic())
                .filter(m -> !visited.contains(m.getName()))
                .sorted(Comparator.comparing((Method m) -> m.getReturnType() == Void.TYPE)
                        .thenComparing(Method::getName))
                .collect(Collectors.toList());

        if (!targets.isEmpty()) {
            color(ITALIC).print(t.getSimpleName() + " targets").line();
            for (Method m : targets) {
                Result result = memo.findResult(new Invocation(m));
                printResultStatus(result);
                color(BOLD).print(m.getName()).color(RESET);
                Class<?> returnType = m.getReturnType();
                if (returnType != Void.TYPE) {
                    print(" : ").print(returnType.getSimpleName());
                }
                line();
                visited.add(m.getName());
            }
        }

        Class<?>[] interfaces = t.getInterfaces();
        for (int i = interfaces.length - 1; i >= 0; i--) {
            printTargets(interfaces[i], visited);
        }
    }

    private void printResultStatus(Result result) {
        if (Objects.nonNull(result) && memo.isResultCurrent(result)) {
            color(GREEN).print("[fresh]  ");
        } else if (Objects.nonNull(result)) {
            color(CYAN).print("[stale]  ");
        } else {
            print("         ");
        }
        color(RESET);
    }

    /**
     * Print the stack trace for an exception, with reflection methods filtered out
     * @param ex the exception
     */
    private void printStackTrace(Throwable ex) {
        synchronized(System.err) {
            color(RED_BRIGHT);
            System.err.println(ex);
            color(RESET);
            boolean last = false;
            for (StackTraceElement el : ex.getStackTrace()) {
                if (el.getClassName().contains(".reflect.")
                        || el.getClassName().equals(Memorizer.class.getName())
                        || Objects.isNull(el.getFileName())) {
                    continue;
                }
                System.err.println("\tat " + el);
                if (last) break;
                last = last || el.getClassName().equals(BuildController.class.getName());
            }
            if (Objects.nonNull(ex.getCause())) {
                System.err.println("Caused by:");
                printStackTrace(ex.getCause());
            }
        }
    }

    private void printMethod(String method, List<Object> params) {
        indent();
        print(method);
        for (Object param : params) {
            print(" ");
            printValue(param);
        }
    }

    private void printValue(Object val) {
        if (val instanceof String) print("'");
        String str = Objects.toString(val);
        if (str.length() > 200) {
            str = str.substring(0, 200) + "...";
        }
        int nl = str.indexOf('\n');
        if (nl >= 0) {
            str = str.substring(0, nl) + "...";
        }
        out.print(str);
        if (val instanceof String) print("'");
    }

    private BuildController<T> color(String... strs) {
        if (colors) {
            for (String str : strs) {
                out.print(str);
            }
        }
        return this;
    }

    private BuildController<T> indent() {
        return print("  ".repeat(calls));
    }

    private BuildController<T> print(Object obj) {
        out.print(Objects.toString(obj));
        return this;
    }

    private void line() {
        out.println();
    }
}
