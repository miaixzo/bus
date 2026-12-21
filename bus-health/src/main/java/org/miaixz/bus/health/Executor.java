/*
 ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~
 ~                                                                           ~
 ~ Copyright (c) 2015-2026 miaixz.org and other contributors.                ~
 ~                                                                           ~
 ~ Licensed under the Apache License, Version 2.0 (the "License");           ~
 ~ you may not use this file except in compliance with the License.          ~
 ~ You may obtain a copy of the License at                                   ~
 ~                                                                           ~
 ~      https://www.apache.org/licenses/LICENSE-2.0                          ~
 ~                                                                           ~
 ~ Unless required by applicable law or agreed to in writing, software       ~
 ~ distributed under the License is distributed on an "AS IS" BASIS,         ~
 ~ WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.  ~
 ~ See the License for the specific language governing permissions and       ~
 ~ limitations under the License.                                            ~
 ~                                                                           ~
 ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~
*/
package org.miaixz.bus.health;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;

import org.miaixz.bus.core.basic.normal.Errors;
import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.errors.ComponentFailure;
import org.miaixz.bus.logger.Logger;

/**
 * A class for executing commands on the command line and returning the results.
 *
 * @author Kimi Liu
 */
@ThreadSafe
public class Executor {

    /**
     * Reports process and file probe failures while preserving partial results and interruption.
     */
    private static final ComponentFailure FAILURES = new ComponentFailure("bus-health", "probe");

    /**
     * Default environment settings to ensure command output uses standard language format.
     */
    private static final String[] DEFAULT_ENV = getDefaultEnv();

    /**
     * System command directories to try when the inherited search path does not resolve an executable.
     */
    private static final List<String> SBIN_DIRS = List.of("/sbin", "/usr/sbin", "/usr/local/sbin", "/usr/pkg/sbin");

    /**
     * Absolute paths of commands previously found in system command directories.
     */
    private static final Map<String, String> SBIN_PATHS = new ConcurrentHashMap<>();

    /**
     * Default maximum runtime of a health command, in milliseconds.
     */
    private static final int DEFAULT_TIMEOUT_MILLIS = 60_000;

    /**
     * Constructs a new Executor instance.
     */
    public Executor() {
        // No initialization required.
    }

    /**
     * Retrieves the default environment settings.
     *
     * @return {@code {"LANGUAGE=C"}} for Windows systems, and {@code {"LC_ALL=C"}} for other systems.
     */
    private static String[] getDefaultEnv() {
        if (Platform.isWindows()) {
            return new String[] { "LANGUAGE=C" };
        } else {
            return new String[] { "LC_ALL=C" };
        }
    }

    /**
     * Executes a command on the local command line and returns the result. This is a convenience method for calling
     * {@link java.lang.Runtime#exec(String)} and capturing the resulting output as a list of strings. On Windows,
     * built-in commands that are not executables may require prefixing the command with {@code cmd.exe /c}.
     *
     * @param cmdToRun The command to run.
     * @return A list of strings representing the command's result, or an empty list if the command fails.
     */
    public static List<String> runNative(String cmdToRun) {
        String[] cmd = cmdToRun.split(Symbol.SPACE);
        return runNative(cmd);
    }

    /**
     * Executes a command on the local command line and returns the result line by line. This is a convenience method
     * for calling {@link java.lang.Runtime#exec(String[])} and capturing the resulting output as a list of strings. On
     * Windows, built-in commands that are not executables may require prefixing the array with the strings
     * {@code cmd.exe} and {@code /c}.
     *
     * @param cmdToRunWithArgs The command and its arguments to run, as an array.
     * @return A list of strings representing the command's result, or an empty list if the command fails.
     */
    public static List<String> runNative(String[] cmdToRunWithArgs) {
        return runNative(cmdToRunWithArgs, DEFAULT_ENV);
    }

    /**
     * Executes a command on the local command line and returns the result line by line. This is a convenience method
     * for calling {@link java.lang.Runtime#exec(String[])} and capturing the resulting output as a list of strings. On
     * Windows, built-in commands that are not executables may require prefixing the array with the strings
     * {@code cmd.exe} and {@code /c}.
     *
     * @param cmdToRunWithArgs The command and its arguments to run, as an array.
     * @param envp             An array of strings, each element of which has the format {@code name=value}, or
     *                         {@code null} if the subprocess should inherit the environment of the current process.
     * @return A list of strings representing the command's result, or an empty list if the command fails.
     */
    public static List<String> runNative(String[] cmdToRunWithArgs, String[] envp) {
        List<String> output = runNative(cmdToRunWithArgs, envp, null);
        return output == null ? Collections.emptyList() : output;
    }

    /**
     * Runs a command and returns output only when it exits with an accepted status.
     *
     * @param command         the executable and its arguments
     * @param successStatuses the accepted exit statuses
     * @return output from a successful command, or {@code null} on failure
     */
    public static List<String> runNativeIfSucceeded(String[] command, int... successStatuses) {
        return runNative(command, DEFAULT_ENV, successStatuses);
    }

    /**
     * Runs a command with an optional exit status check.
     *
     * @param cmdToRunWithArgs the executable and its arguments
     * @param envp             the replacement environment, or {@code null} to inherit it
     * @param successStatuses  the accepted exit statuses, or {@code null} to accept all
     * @return the command output, or {@code null} on failure
     */
    private static List<String> runNative(String[] cmdToRunWithArgs, String[] envp, int[] successStatuses) {
        Process p = null;
        boolean abort = false;
        try {
            p = startInPath(cmdToRunWithArgs, envp);
            Process running = p;
            return awaitOutput(() -> {
                List<String> output = getProcessOutput(running, cmdToRunWithArgs);
                if (successStatuses == null) {
                    return output;
                }
                int status = running.waitFor();
                return Arrays.stream(successStatuses).anyMatch(accepted -> accepted == status) ? output : null;
            });
        } catch (TimeoutException e) {
            abort = true;
            Logger.debug(false, "Health", "Stopped command {} after its timeout", Arrays.toString(cmdToRunWithArgs));
        } catch (InterruptedException e) {
            abort = true;
            FAILURES.failed(Errors.Type.CANCELLED, e);
            Logger.trace(
                    true,
                    "Health",
                    "Interrupted while reading output from {}: {}",
                    Arrays.toString(cmdToRunWithArgs),
                    e.getClass().getSimpleName());
            Thread.currentThread().interrupt();
        } catch (SecurityException | IOException e) {
            FAILURES.failed(Errors.Type.IO_FAILURE, e);
            Logger.trace(
                    false,
                    "Health",
                    "Couldn't run command {}: {}",
                    Arrays.toString(cmdToRunWithArgs),
                    e.getClass().getSimpleName());
        } finally {
            // Ensure all resources are freed
            if (abort) {
                abortProcess(p);
            } else if (p != null) {
                destroyProcess(p);
            }
        }
        return null;
    }

    /**
     * Starts a command, retrying with a system command directory when its name is not found.
     *
     * @param command the executable and arguments
     * @param envp    the optional replacement environment
     * @return the running process
     * @throws IOException if no command could be started
     */
    private static Process startInPath(String[] command, String[] envp) throws IOException {
        String name = command.length == Normal._0 ? Normal.EMPTY : command[Normal._0];
        String known = SBIN_PATHS.get(name);
        if (known != null) {
            try {
                return start(withExecutable(command, known), envp, ProcessBuilder.Redirect.DISCARD);
            } catch (IOException e) {
                SBIN_PATHS.remove(name, known);
            }
        }
        try {
            return start(command, envp, ProcessBuilder.Redirect.DISCARD);
        } catch (IOException e) {
            if (!Platform.isWindows() && !name.isEmpty() && name.indexOf(Symbol.C_SLASH) < Normal._0) {
                for (String dir : SBIN_DIRS) {
                    File executable = new File(dir, name);
                    if (executable.isFile() && executable.canExecute()) {
                        String path = executable.getPath();
                        Process process = start(withExecutable(command, path), envp, ProcessBuilder.Redirect.DISCARD);
                        SBIN_PATHS.put(name, path);
                        return process;
                    }
                }
            }
            throw e;
        }
    }

    /**
     * Copies a command with a different executable path.
     *
     * @param command the original command
     * @param path    the resolved executable
     * @return the command using that executable
     */
    private static String[] withExecutable(String[] command, String path) {
        String[] resolved = command.clone();
        resolved[Normal._0] = path;
        return resolved;
    }

    /**
     * Starts a process without giving it interactive input.
     *
     * @param command the executable and arguments
     * @param envp    the optional replacement environment
     * @param error   how to handle standard error
     * @return the running process
     * @throws IOException if the process cannot be started
     */
    private static Process start(String[] command, String[] envp, ProcessBuilder.Redirect error) throws IOException {
        ProcessBuilder builder = new ProcessBuilder(command).redirectError(error);
        if (envp != null) {
            Map<String, String> environment = builder.environment();
            environment.clear();
            for (String variable : envp) {
                int equals = variable.indexOf(Symbol.C_EQUAL, Normal._1);
                if (equals > Normal._0) {
                    environment.put(variable.substring(Normal._0, equals), variable.substring(equals + Normal._1));
                }
            }
        }
        Process process = builder.start();
        closeSilently(process.getOutputStream());
        return process;
    }

    /**
     * Reads process output on a daemon thread so a blocked pipe cannot hold the caller past the timeout.
     *
     * @param read the output reader
     * @param <T>  type of captured output
     * @return the captured output
     * @throws InterruptedException if the caller was interrupted
     * @throws TimeoutException     if the command did not finish in time
     * @throws IOException          if the reader failed
     */
    private static <T> T awaitOutput(Callable<T> read) throws InterruptedException, TimeoutException, IOException {
        FutureTask<T> task = new FutureTask<>(read);
        Thread reader = new Thread(task, "bus-health-command-output");
        reader.setDaemon(true);
        reader.start();
        int timeout = Builder.get(Builder._COMMAND_TIMEOUT, DEFAULT_TIMEOUT_MILLIS);
        try {
            return timeout > Normal._0 ? task.get(timeout, TimeUnit.MILLISECONDS) : task.get();
        } catch (ExecutionException e) {
            throw new IOException("Unable to read command output", e.getCause());
        } finally {
            task.cancel(true);
        }
    }

    /**
     * Terminates a command and its children after timeout or interruption.
     *
     * @param process the command to terminate, if started
     */
    private static void stopTimedOutProcess(Process process) {
        if (process != null) {
            try {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
            } finally {
                process.destroyForcibly();
            }
        }
    }

    /**
     * Stops a process off the caller's thread because closing a pipe held by a child can block.
     *
     * @param process the process whose command was abandoned
     */
    private static void abortProcess(Process process) {
        if (process != null) {
            Thread cleanup = new Thread(() -> stopTimedOutProcess(process), "bus-health-command-cleanup");
            cleanup.setDaemon(true);
            cleanup.start();
        }
    }

    /**
     * Handles the destroy process operation.
     *
     * @param p the p
     */
    static void destroyProcess(Process p) {
        // Windows and Solaris don't close descriptors on destroy, so must be handled separately.
        if (Platform.isWindows() || Platform.isSolaris()) {
            closeSilently(p.getOutputStream());
            closeSilently(p.getInputStream());
            closeSilently(p.getErrorStream());
        }
        p.destroy();
    }

    /**
     * Closes a process stream and ignores failures.
     *
     * @param closeable The process stream to close.
     */
    private static void closeSilently(Closeable closeable) {
        try {
            closeable.close();
        } catch (IOException e) {
            // Do nothing on failure.
        }
    }

    /**
     * Retrieves the output from a process and stores it as a list of strings.
     *
     * @param p   The process that was run.
     * @param cmd The command array that was executed.
     * @return A list of strings representing the process's output.
     */
    private static List<String> getProcessOutput(Process p, String[] cmd) {
        ArrayList<String> sa = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(p.getInputStream(), Charset.defaultCharset()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                sa.add(line);
            }
            p.waitFor();
        } catch (IOException e) {
            Logger.trace(
                    true,
                    "Health",
                    "Problem reading output from {}: {}",
                    Arrays.toString(cmd),
                    e.getClass().getSimpleName());
        } catch (InterruptedException ie) {
            FAILURES.failed(Errors.Type.CANCELLED, ie);
            Logger.trace(
                    true,
                    "Health",
                    "Interrupted while reading output from {}: {}",
                    Arrays.toString(cmd),
                    ie.getClass().getSimpleName());
            Thread.currentThread().interrupt();
        }
        return sa;
    }

    /**
     * Returns the first line of response from the specified command.
     *
     * @param cmd2launch The command to launch.
     * @return The response string, or an empty string if the command fails.
     */
    public static String getFirstAnswer(String cmd2launch) {
        return getAnswerAt(cmd2launch, 0);
    }

    /**
     * Returns the configured command prefix used for controlled privileged access.
     *
     * @return The configured prefix, or an empty string when privileged access is disabled.
     */
    static String getPrivilegedPrefix() {
        return Platform.isLinux() ? Builder.get(Builder._LINUX_PRIVILEGED_PREFIX, Normal.EMPTY).trim() : Normal.EMPTY;
    }

    /**
     * Checks whether a command is allowed to use the configured privileged prefix.
     *
     * @param command The command to check.
     * @return {@code true} when the executable is allowlisted.
     */
    static boolean isPrivilegedCommandAllowed(String command) {
        if (command == null || command.isBlank()) {
            return false;
        }
        String commandPath = command.trim().split("\\s+", 2)[0];
        String commandName = new File(commandPath).getName();
        if (commandName.isEmpty()) {
            return false;
        }
        for (String allowed : parseAllowlist(Builder.get(Builder._LINUX_PRIVILEGED_ALLOWLIST, Normal.EMPTY))) {
            if (allowed.indexOf(File.separatorChar) >= 0) {
                if (allowed.equals(commandPath)) {
                    return true;
                }
            } else if (allowed.equals(commandName)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Builds a binary-safe command for privileged file reading.
     *
     * @param filename The file to read.
     * @return The command and its arguments.
     */
    static String[] buildPrivilegedFileCommand(String filename) {
        List<String> command = new ArrayList<>(Arrays.asList(getPrivilegedPrefix().split("\\s+")));
        command.add("cat");
        command.add(filename);
        return command.toArray(Normal.EMPTY_STRING_ARRAY);
    }

    /**
     * Reads a file as bytes using the controlled privileged command.
     *
     * @param filename    The file to read.
     * @param reportError Whether failures should be logged as errors.
     * @return The file contents, or an empty array when the read fails.
     */
    static byte[] readBytesWithPrivilege(String filename, boolean reportError) {
        Process process = null;
        boolean abort = false;
        try {
            process = start(buildPrivilegedFileCommand(filename), null, ProcessBuilder.Redirect.PIPE);
            Process running = process;
            return awaitOutput(() -> readPrivilegedOutput(running, reportError));
        } catch (TimeoutException e) {
            abort = true;
            Logger.debug(false, "Health", "Privileged file read timed out");
        } catch (SecurityException | IOException e) {
            FAILURES.failed(Errors.Type.IO_FAILURE, e);
            Logger.debug(false, "Health", "Privileged file read failed: {}", e.getClass().getSimpleName());
        } catch (InterruptedException e) {
            abort = true;
            FAILURES.failed(Errors.Type.CANCELLED, e);
            Thread.currentThread().interrupt();
            Logger.debug(false, "Health", "Privileged file read interrupted");
        } finally {
            if (abort) {
                abortProcess(process);
            } else if (process != null) {
                destroyProcess(process);
            }
        }
        return Normal.EMPTY_BYTE_ARRAY;
    }

    /**
     * Reads binary output and drains diagnostics concurrently.
     *
     * @param process     the privileged process
     * @param reportError whether to log errors at error level
     * @return the file contents, or an empty array on failure
     * @throws IOException          if a process stream fails
     * @throws InterruptedException if interrupted
     * @throws ExecutionException   if the diagnostic read fails
     */
    private static byte[] readPrivilegedOutput(Process process, boolean reportError)
            throws IOException, InterruptedException, ExecutionException {
        try (InputStream input = process.getInputStream(); InputStream error = process.getErrorStream()) {
            FutureTask<byte[]> stderr = new FutureTask<>(error::readAllBytes);
            Thread reader = new Thread(stderr, "bus-health-command-error");
            reader.setDaemon(true);
            reader.start();
            byte[] stdout = input.readAllBytes();
            int exitCode = process.waitFor();
            String diagnostic = new String(stderr.get(), Charset.UTF_8).trim();
            if (exitCode == Normal._0) {
                return stdout;
            }
            if (reportError) {
                Logger.error(false, "Health", "Privileged file read exited with code {}: {}", exitCode, diagnostic);
            } else {
                Logger.debug(false, "Health", "Privileged file read exited with code {}: {}", exitCode, diagnostic);
            }
        }
        return Normal.EMPTY_BYTE_ARRAY;
    }

    /**
     * Parses a comma-separated command allowlist into normalized, immutable entries.
     *
     * @param value configured allowlist value
     * @return immutable set of non-blank allowlist entries
     */
    private static Set<String> parseAllowlist(String value) {
        if (value == null || value.isBlank()) {
            return Collections.emptySet();
        }
        return Arrays.stream(value.split(Symbol.COMMA)).map(String::trim).filter(entry -> !entry.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Executes a command that may require elevated privileges.
     *
     * @param cmdToRun The command to run.
     * @return A list of strings representing the command's result, or an empty list if the command fails.
     */
    public static List<String> runPrivilegedNative(String cmdToRun) {
        String prefix = getPrivilegedPrefix();
        if (prefix.isEmpty() || IdGroup.isElevated()) {
            Logger.debug(
                    false,
                    "Health",
                    "Privileged command prefix skipped: prefixConfigured={}, elevated={}",
                    !prefix.isEmpty(),
                    IdGroup.isElevated());
            return runNative(cmdToRun);
        }
        if (!isPrivilegedCommandAllowed(cmdToRun)) {
            Logger.debug(
                    false,
                    "Health",
                    "Privileged command not allowlisted, running without prefix: command={}",
                    cmdToRun.split(Symbol.SPACE)[0]);
            return runNative(cmdToRun);
        }
        String privilegedCmd = prefix + Symbol.SPACE + cmdToRun;
        Logger.debug(
                true,
                "Health",
                "Executing privileged command: command={}, prefixConfigured={}",
                cmdToRun.split(Symbol.SPACE)[0],
                !prefix.isEmpty());
        return runNative(privilegedCmd);
    }

    /**
     * Returns the first line of response from the specified privileged command.
     *
     * @param cmd2launch The command to launch.
     * @return The response string, or an empty string if the command fails.
     */
    public static String getFirstPrivilegedAnswer(String cmd2launch) {
        List<String> sa = runPrivilegedNative(cmd2launch);
        return sa.isEmpty() ? Normal.EMPTY : sa.get(0);
    }

    /**
     * Returns the response at the specified line index (0-based) after running the given command.
     *
     * @param cmd2launch The command to launch.
     * @param answerIdx  The line index in the command's response.
     * @return The full line from the response, or an empty string if the index is invalid or the command fails to run.
     */
    public static String getAnswerAt(String cmd2launch, int answerIdx) {
        List<String> sa = Executor.runNative(cmd2launch);

        if (answerIdx >= 0 && answerIdx < sa.size()) {
            return sa.get(answerIdx);
        }
        return Normal.EMPTY;
    }

}
