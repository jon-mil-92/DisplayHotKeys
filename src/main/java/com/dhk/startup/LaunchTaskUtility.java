/*
 * Display Hot Keys
 * Copyright © 2024-2026 Jonathan R. Miller
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of version 3 of the GNU
 * General Public License as published by the Free Software Foundation, together with the additional terms under section
 * 7 of that License in ADDITIONAL_TERMS.txt.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied
 * warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License and the additional terms along with this program in
 * LICENSE.txt and ADDITIONAL_TERMS.txt. If not, see <https://www.gnu.org/licenses/>.
 */
package com.dhk.startup;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import com.dhk.main.VersionRetriever;

/**
 * Registers the task that runs this application with the highest available privileges, so the launcher can start the
 * application elevated without a consent prompt after the first launch. The task's logon trigger carries the run on
 * startup state.
 *
 * @author Jonathan R. Miller
 */
public class LaunchTaskUtility {

    /**
     * Name the scheduled task is registered under.
     */
    private static final String TASK_NAME = "Display Hot Keys";

    /**
     * Command line utility that queries and registers scheduled tasks.
     */
    private static final String TASK_COMMAND = "schtasks";

    /**
     * Exit code the task command returns when it succeeds.
     */
    private static final int TASK_COMMAND_SUCCESS = 0;

    /**
     * Priority the task runs the application at, which gives it the normal processor, disk, and memory priority of an
     * application started from Explorer. The scheduler's default of 7 runs the application as a background process.
     */
    private static final String NORMAL_TASK_PRIORITY = "4";

    /**
     * Priority the scheduler gives a task by default, which runs the application as a background process. A task that
     * records a version and carries no priority element was set to this by the user.
     */
    private static final String BACKGROUND_TASK_PRIORITY = "7";

    /**
     * Opening tag of the task definition's triggers block.
     */
    private static final String TRIGGERS_OPEN_ELEMENT = "<Triggers>";

    /**
     * Closing tag of the task definition's triggers block.
     */
    private static final String TRIGGERS_CLOSE_ELEMENT = "</Triggers>";

    /**
     * Opening tag of the logon trigger without its closing bracket, so it also matches the self-closing form.
     */
    private static final String LOGON_TRIGGER_ELEMENT = "<LogonTrigger";

    /**
     * Element that marks the enclosing trigger as disabled.
     */
    private static final String DISABLED_ELEMENT = "<Enabled>false</Enabled>";

    /**
     * Opening tag of the task definition's priority. The scheduler stores its background default of 7 as no priority
     * element at all, so only a task with some other priority carries this tag.
     */
    private static final String PRIORITY_OPEN_ELEMENT = "<Priority>";

    /**
     * Closing tag of the task definition's priority, which ends the value read from and written to the definition.
     */
    private static final String PRIORITY_CLOSE_ELEMENT = "</Priority>";

    /**
     * Opening tag of the task definition's version, which holds the version of the application that last registered the
     * task. Versions before 5.1.0 never wrote one, so a task with this tag already had its priority set.
     */
    private static final String VERSION_OPEN_ELEMENT = "<Version>";

    /**
     * Closing tag of the task definition's version.
     */
    private static final String VERSION_CLOSE_ELEMENT = "</Version>";

    /**
     * Byte order mark the task command requires ahead of a task definition, which little endian UTF-16 writes as the
     * bytes FF FE.
     */
    private static final String BYTE_ORDER_MARK = "\uFEFF";

    /**
     * Path of the packaged executable the task runs, or null in a development run that has none.
     */
    private static final String APP_EXE_PATH = resolveAppExePath();

    /**
     * Version of this application, which the task records so a task registered by another version is rewritten.
     */
    private static final String APP_VERSION = VersionRetriever.getVersion();

    /**
     * Default constructor for the {@link LaunchTaskUtility} class.
     */
    public LaunchTaskUtility() {
    }

    /**
     * Registers the task when it is missing or no longer matches this copy of the application, so the launcher can
     * start the application elevated without a consent prompt after the first launch.
     *
     * @param runOnStartup
     *            - Whether the task's logon trigger should be enabled
     *
     * @return True if the task is registered and current, false otherwise
     */
    public static boolean registerTask(boolean runOnStartup) {
        // Everything below builds the definition around this path, so nothing past here has to null check it again
        if (APP_EXE_PATH == null) {
            return false;
        }

        String taskXml = queryTaskXml();

        // Re-registering on every launch would spawn a process each time, so only do so when the task is out of date
        if (isTaskCurrent(taskXml, runOnStartup)) {
            return true;
        }

        return writeTask(runOnStartup, resolveTaskPriority(taskXml));
    }

    /**
     * Gets the path of the executable the task runs, which is also what starts the application upon login.
     *
     * @return The application executable path, or null when it does not resolve to an executable
     */
    public static String getAppExePath() {
        return APP_EXE_PATH;
    }

    /**
     * Determines whether the task is registered for the current account.
     *
     * @return True if the task is registered, false otherwise
     */
    public static boolean isTaskRegistered() {
        return queryTaskXml() != null;
    }

    /**
     * Deletes the task, which takes the same rights the task was registered with.
     *
     * @return True if the task is no longer registered, false if it could not be deleted
     */
    public static boolean deleteTask() {
        runTaskCommand("/Delete", "/TN", TASK_NAME, "/F");

        // A delete this account lacks the rights for still leaves the task behind, so confirm it is really gone
        return !isTaskRegistered();
    }

    /**
     * Reads the logon trigger state the registered task currently carries, which is the state the system will actually
     * act on rather than the one that was last requested.
     *
     * @return True if a task is registered and its logon trigger is enabled, false otherwise
     */
    public static boolean isStartOnLogonEnabled() {
        String taskXml = queryTaskXml();

        return taskXml != null && isTriggerEnabled(taskXml);
    }

    /**
     * Resolves the path of the executable that the task runs.
     *
     * @return The application executable path, or null when the application is not running from its own executable
     */
    private static String resolveAppExePath() {
        /*
         * Only the packaged launcher sets this, and it is the executable both the installed and portable packages run.
         * A development run has no executable of its own, and registering a task that starts a class output directory
         * would only yield one that can never start the application
         */
        return System.getProperty("jpackage.app-path");
    }

    /**
     * Reads the registered task definition.
     *
     * @return The task definition XML, or null when the task is not registered
     */
    private static String queryTaskXml() {
        return runTaskCommand("/Query", "/TN", TASK_NAME, "/XML");
    }

    /**
     * Runs the task command line utility with the given arguments.
     *
     * @param taskArguments
     *            - The arguments to pass to the task command line utility
     *
     * @return The command's output, or null if the command failed
     */
    private static String runTaskCommand(String... taskArguments) {
        List<String> taskCommand = new ArrayList<String>();
        taskCommand.add(TASK_COMMAND);
        taskCommand.addAll(Arrays.asList(taskArguments));

        ProcessBuilder taskCommandBuilder = new ProcessBuilder(taskCommand);
        taskCommandBuilder.redirectErrorStream(true);

        try {
            Process taskProcess = taskCommandBuilder.start();

            // Read the whole output before waiting, so the utility never blocks on a full pipe
            String taskOutput = new String(taskProcess.getInputStream().readAllBytes(), StandardCharsets.UTF_8);

            return taskProcess.waitFor() == TASK_COMMAND_SUCCESS ? taskOutput : null;
        } catch (IOException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();

            return null;
        }
    }

    /**
     * Determines whether the task is registered and already matches the running executable, the wanted logon trigger
     * state, the wanted instance policy, and this application's version. The scheduler rewrites the whitespace of the
     * definition it stores, so each built element is matched without its own.
     *
     * @param taskXml
     *            - The registered task definition XML, or null when the task is not registered
     * @param runOnStartup
     *            - The wanted logon trigger state
     *
     * @return True if the registered task matches the current executable, trigger state, policy, and version
     */
    private static boolean isTaskCurrent(String taskXml, boolean runOnStartup) {
        if (taskXml == null) {
            return false;
        }

        // A portable copy may have moved since the task was registered, leaving a task that silently fails to start
        if (!taskXml.contains(buildCommand().strip())) {
            return false;
        }

        // A task registered by an earlier version suppresses a second instance, so rewrite it when the policy is stale
        if (!taskXml.contains(buildMultipleInstancesPolicy().strip())) {
            return false;
        }

        // A task registered by another version is rewritten, so the version it records is always the one running
        if (!taskXml.contains(buildVersion().strip())) {
            return false;
        }

        return isTriggerEnabled(taskXml) == runOnStartup;
    }

    /**
     * Builds the command element, which holds the path of the executable the task runs.
     *
     * @return The command XML
     */
    private static String buildCommand() {
        return "      <Command>" + escapeXml(APP_EXE_PATH) + "</Command>\n";
    }

    /**
     * Escapes the characters that would otherwise terminate or corrupt the enclosing XML element, since an installation
     * path may legitimately contain an ampersand.
     *
     * @param text
     *            - The text to escape
     *
     * @return The escaped text
     */
    private static String escapeXml(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /**
     * Builds the multiple instances policy element. The task starts a second instance in parallel so it reaches the
     * single-instance check and reports that the application is already running, instead of dropping the launch.
     *
     * @return The multiple instances policy XML
     */
    private static String buildMultipleInstancesPolicy() {
        return "    <MultipleInstancesPolicy>Parallel</MultipleInstancesPolicy>\n";
    }

    /**
     * Builds the version element, which records the version of the application that registered the task.
     *
     * @return The version XML
     */
    private static String buildVersion() {
        return "    " + VERSION_OPEN_ELEMENT + APP_VERSION + VERSION_CLOSE_ELEMENT + "\n";
    }

    /**
     * Reads the logon trigger state out of a task definition.
     *
     * @param taskXml
     *            - The task definition XML to read
     *
     * @return True if the logon trigger is enabled, false otherwise
     */
    private static boolean isTriggerEnabled(String taskXml) {
        int triggersStart = taskXml.indexOf(TRIGGERS_OPEN_ELEMENT);
        int triggersEnd = taskXml.indexOf(TRIGGERS_CLOSE_ELEMENT, triggersStart);

        // A definition carrying no trigger block cannot start the application upon login
        if (triggersStart == -1 || triggersEnd == -1) {
            return false;
        }

        String triggers = taskXml.substring(triggersStart + TRIGGERS_OPEN_ELEMENT.length(), triggersEnd);

        // Neither can one whose trigger block is empty, which is what a definition stripped of its trigger leaves
        if (triggers.indexOf(LOGON_TRIGGER_ELEMENT) == -1) {
            return false;
        }

        /*
         * The scheduler rewrites the definition it stores, collapsing an enabled trigger to a self-closing element that
         * omits the default, so detect the disabled state and infer the enabled one rather than matching what was
         * written. The search stays inside the trigger block because the settings block carries its own enabled element
         * that reflects the whole task rather than the trigger
         */
        return !triggers.contains(DISABLED_ELEMENT);
    }

    /**
     * Resolves the priority to register the task with, which keeps the registered task's own priority. A task from
     * before 5.1.0 is still at the background default it was registered with, so it gets the normal priority instead.
     *
     * @param taskXml
     *            - The registered task definition XML, or null when the task is not registered
     *
     * @return The priority to register the task with
     */
    private static String resolveTaskPriority(String taskXml) {
        if (taskXml == null) {
            return NORMAL_TASK_PRIORITY;
        }

        int priorityOpenIndex = taskXml.indexOf(PRIORITY_OPEN_ELEMENT);

        // The scheduler stores the background default as no priority, which only a task with a version was set to
        if (priorityOpenIndex == -1) {
            return taskXml.contains(VERSION_OPEN_ELEMENT) ? BACKGROUND_TASK_PRIORITY : NORMAL_TASK_PRIORITY;
        }

        int priorityStart = priorityOpenIndex + PRIORITY_OPEN_ELEMENT.length();
        int priorityEnd = taskXml.indexOf(PRIORITY_CLOSE_ELEMENT, priorityStart);

        // A priority element that never closes holds no value to keep
        if (priorityEnd == -1) {
            return NORMAL_TASK_PRIORITY;
        }

        return taskXml.substring(priorityStart, priorityEnd);
    }

    /**
     * Writes the task from a task definition file, replacing any existing registration.
     *
     * @param runOnStartup
     *            - Whether the task's logon trigger should be enabled
     * @param priority
     *            - The priority the task runs the application at
     *
     * @return True if the task was registered, false when registration failed
     */
    private static boolean writeTask(boolean runOnStartup, String priority) {
        Path taskDefinitionFile = null;

        try {
            taskDefinitionFile = Files.createTempFile("DisplayHotKeys", ".xml");

            /*
             * The task command line utility only reads task definitions encoded as little endian UTF-16, and it rejects
             * one lacking a byte order mark as malformed, so write the mark ahead of the definition
             */
            Files.writeString(taskDefinitionFile, BYTE_ORDER_MARK + buildTaskDefinition(runOnStartup, priority),
                    StandardCharsets.UTF_16LE);

            return runTaskCommand("/Create", "/TN", TASK_NAME, "/XML", taskDefinitionFile.toString(), "/F") != null;
        } catch (IOException e) {
            return false;
        } finally {
            if (taskDefinitionFile != null) {
                try {
                    Files.deleteIfExists(taskDefinitionFile);
                } catch (IOException e) {
                    e.printStackTrace();
                }
            }
        }
    }

    /**
     * Builds the task definition. The command line utility's own flags force settings that would stop the application
     * from starting on battery power and would terminate it when a laptop is unplugged, so the definition is supplied
     * as XML instead to turn those off.
     *
     * @param runOnStartup
     *            - Whether the logon trigger should be enabled
     * @param priority
     *            - The priority the task runs the application at
     *
     * @return The task definition XML
     */
    private static String buildTaskDefinition(boolean runOnStartup, String priority) {
        StringBuilder taskDefinition = new StringBuilder();

        taskDefinition.append("<?xml version=\"1.0\" encoding=\"UTF-16\"?>\n");
        taskDefinition.append("<Task version=\"1.2\" ");
        taskDefinition.append("xmlns=\"http://schemas.microsoft.com/windows/2004/02/mit/task\">\n");
        taskDefinition.append("  <RegistrationInfo>\n");
        taskDefinition.append("    <Author>Jonathan R. Miller</Author>\n");
        taskDefinition.append("    <Description>Launches Display Hot Keys</Description>\n");
        taskDefinition.append(buildVersion());
        taskDefinition.append("  </RegistrationInfo>\n");
        taskDefinition.append("  <Principals>\n");
        taskDefinition.append("    <Principal id=\"Author\">\n");
        taskDefinition.append("      <LogonType>InteractiveToken</LogonType>\n");
        taskDefinition.append("      <RunLevel>HighestAvailable</RunLevel>\n");
        taskDefinition.append("    </Principal>\n");
        taskDefinition.append("  </Principals>\n");
        taskDefinition.append("  <Settings>\n");
        taskDefinition.append(buildMultipleInstancesPolicy());
        taskDefinition.append("    <DisallowStartIfOnBatteries>false</DisallowStartIfOnBatteries>\n");
        taskDefinition.append("    <StopIfGoingOnBatteries>false</StopIfGoingOnBatteries>\n");
        taskDefinition.append("    <AllowHardTerminate>false</AllowHardTerminate>\n");
        taskDefinition.append("    <StartWhenAvailable>false</StartWhenAvailable>\n");
        taskDefinition.append("    <RunOnlyIfNetworkAvailable>false</RunOnlyIfNetworkAvailable>\n");
        taskDefinition.append("    <IdleSettings>\n");
        taskDefinition.append("      <StopOnIdleEnd>false</StopOnIdleEnd>\n");
        taskDefinition.append("      <RestartOnIdle>false</RestartOnIdle>\n");
        taskDefinition.append("    </IdleSettings>\n");
        taskDefinition.append("    <AllowStartOnDemand>true</AllowStartOnDemand>\n");
        taskDefinition.append("    <Enabled>true</Enabled>\n");
        taskDefinition.append("    <Hidden>false</Hidden>\n");
        taskDefinition.append("    <RunOnlyIfIdle>false</RunOnlyIfIdle>\n");
        taskDefinition.append("    <ExecutionTimeLimit>PT0S</ExecutionTimeLimit>\n");
        taskDefinition.append(buildPriority(priority));
        taskDefinition.append("  </Settings>\n");
        taskDefinition.append("  <Triggers>\n");
        taskDefinition.append(buildLogonTrigger(runOnStartup));
        taskDefinition.append("  </Triggers>\n");
        taskDefinition.append("  <Actions Context=\"Author\">\n");
        taskDefinition.append("    <Exec>\n");
        taskDefinition.append(buildCommand());
        taskDefinition.append("    </Exec>\n");
        taskDefinition.append("  </Actions>\n");
        taskDefinition.append("</Task>\n");

        return taskDefinition.toString();
    }

    /**
     * Builds the priority element, which sets the processor, disk, and memory priority of the application it starts.
     *
     * @param priority
     *            - The priority the task runs the application at
     *
     * @return The priority XML
     */
    private static String buildPriority(String priority) {
        return "    " + PRIORITY_OPEN_ELEMENT + priority + PRIORITY_CLOSE_ELEMENT + "\n";
    }

    /**
     * Builds the logon trigger element. The trigger stays in the definition when the application should not start on
     * login and is disabled instead, so the task itself survives to keep starting the application elevated.
     *
     * @param runOnStartup
     *            - Whether the logon trigger should be enabled
     *
     * @return The logon trigger XML
     */
    private static String buildLogonTrigger(boolean runOnStartup) {
        StringBuilder logonTrigger = new StringBuilder();

        logonTrigger.append("    <LogonTrigger>\n");
        logonTrigger.append("      <Enabled>" + runOnStartup + "</Enabled>\n");
        logonTrigger.append("    </LogonTrigger>\n");

        return logonTrigger.toString();
    }

}
