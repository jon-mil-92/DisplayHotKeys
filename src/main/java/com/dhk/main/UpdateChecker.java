/*
 * Display Hot Keys
 * Copyright © 2024-2027 Jonathan R. Miller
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
package com.dhk.main;

import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.function.Consumer;

import javax.swing.SwingUtilities;
import javax.swing.Timer;

import com.dhk.model.DhkModel;

/**
 * Decides when GitHub is queried for the latest version, for the automatic check and the "About App" dialog alike. Both
 * share the outcome of the last query, which is saved so that a restart does not query again too soon.
 *
 * @author Jonathan R. Miller
 */
public class UpdateChecker {

    private DhkModel model;
    private Runnable availabilityAction;
    private VersionRetriever versionRetriever;
    private long lastQueryMillis;
    private boolean lastQueryConnected;
    private long waitUntilMillis;
    private String latestVersion;
    private volatile boolean updateAvailable;

    /**
     * Delay before the first automatic check, which keeps the network and the saved outcome out of the launch.
     */
    private static final int FIRST_CHECK_DELAY_MS = 10_000;

    /**
     * Minutes to wait after a query that could not connect, which is also how often the automatic check compares the
     * time. Windows pauses timers during sleep, so one timer set to the user's interval would run late.
     */
    private static final int RECHECK_MINUTES = 15;

    /**
     * Number of milliseconds in a minute, which the elapsed time is compared in.
     */
    private static final int MILLIS_PER_MINUTE = 60_000;

    /**
     * Hours that must pass before the "About App" dialog queries again, which is as long as GitHub's rate limit window.
     */
    private static final int ABOUT_QUERY_HOURS = 1;

    /**
     * Path of the file that keeps the last query's outcome. It is internal to the application, so it stays out of the
     * settings file and the documents folder.
     */
    private static final Path OUTCOME_FILE_PATH = Path.of(System.getProperty("user.home"), "AppData", "Local",
            "DisplayHotKeys", "update-check.properties");

    /**
     * Property holding when the last query was sent.
     */
    private static final String LAST_QUERY_PROPERTY = "lastQueryMillis";

    /**
     * Property holding whether the last query connected.
     */
    private static final String LAST_QUERY_CONNECTED_PROPERTY = "lastQueryConnected";

    /**
     * Property holding the time GitHub asked to wait for.
     */
    private static final String WAIT_UNTIL_PROPERTY = "waitUntilMillis";

    /**
     * Property holding the last version a query resolved.
     */
    private static final String LATEST_VERSION_PROPERTY = "latestVersion";

    /**
     * Constructor for the {@link UpdateChecker} class.
     *
     * @param model
     *            - The model for the application
     * @param availabilityAction
     *            - The action to run on the AWT event dispatching thread after every check
     */
    public UpdateChecker(DhkModel model, Runnable availabilityAction) {
        this.model = model;
        this.availabilityAction = availabilityAction;

        latestVersion = VersionRetriever.UNKNOWN_VERSION;
    }

    /**
     * Starts checking for updates automatically for as long as the application runs.
     */
    public void start() {
        Timer checkTimer = new Timer(RECHECK_MINUTES * MILLIS_PER_MINUTE, new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                checkForUpdates();
            }
        });

        checkTimer.setInitialDelay(FIRST_CHECK_DELAY_MS);
        checkTimer.start();
    }

    /**
     * Checks for updates automatically, which queries GitHub only once the user's hours have passed and never when the
     * automatic check is off. Must be called on the AWT event dispatching thread.
     */
    public void checkForUpdates() {
        if (model.isUpdateCheckEnabled()) {
            startCheckThread(model.getUpdateCheckInterval(), null);
        }
    }

    /**
     * Finds the latest version for the "About App" dialog, whether or not the automatic check is on. Must be called on
     * the AWT event dispatching thread.
     *
     * @param versionAction
     *            - The action to give the latest version to on the AWT event dispatching thread
     */
    public void findLatestVersion(Consumer<String> versionAction) {
        startCheckThread(ABOUT_QUERY_HOURS, versionAction);
    }

    /**
     * Determines whether the latest known version is newer than this one.
     *
     * @return True if an update is known to be available, otherwise false
     */
    public boolean isUpdateAvailable() {
        return updateAvailable;
    }

    /**
     * Determines whether the latest released version is greater than the current version. An unknown or malformed
     * version on either side is treated as not newer, so an update is only announced on a confident comparison.
     *
     * @param latestVersion
     *            - The latest released version in "MAJOR.MINOR.PATCH" form
     * @param currentVersion
     *            - The current version in "MAJOR.MINOR.PATCH" form
     *
     * @return True if the latest version is greater than the current version, otherwise false
     */
    public static boolean isNewerVersion(String latestVersion, String currentVersion) {
        String[] latestParts = latestVersion.split("\\.");
        String[] currentParts = currentVersion.split("\\.");

        if (latestParts.length != 3 || currentParts.length != 3) {
            return false;
        }

        try {
            for (int componentIndex = 0; componentIndex < 3; componentIndex++) {
                int latestComponent = Integer.parseInt(latestParts[componentIndex]);
                int currentComponent = Integer.parseInt(currentParts[componentIndex]);

                if (latestComponent != currentComponent) {
                    return latestComponent > currentComponent;
                }
            }
        } catch (NumberFormatException _) {
            return false;
        }

        return false;
    }

    /**
     * Deletes the saved outcome of the last query, then its folder when nothing else is left in it.
     */
    public static void deleteSavedOutcome() {
        File outcomeFile = OUTCOME_FILE_PATH.toFile();

        outcomeFile.delete();
        outcomeFile.getParentFile().delete();
    }

    /**
     * Resolves the latest version on a background daemon thread, which queries GitHub only when a query is due and
     * otherwise reuses the last known version.
     *
     * @param queryHours
     *            - The hours that must pass between queries
     * @param versionAction
     *            - The action to give the latest version to on the AWT event dispatching thread (not required)
     */
    private void startCheckThread(int queryHours, Consumer<String> versionAction) {
        final int intervalMinutes = queryHours * 60;

        Thread checkThread = new Thread(new Runnable() {
            @Override
            public void run() {
                final String resolvedVersion = resolveLatestVersion(intervalMinutes);

                SwingUtilities.invokeLater(new Runnable() {
                    @Override
                    public void run() {
                        availabilityAction.run();

                        if (versionAction != null) {
                            versionAction.accept(resolvedVersion);
                        }
                    }
                });
            }
        }, "dhk-update-check");

        checkThread.setDaemon(true);
        checkThread.start();
    }

    /**
     * Resolves the latest version, one caller at a time, so a second caller reuses the first one's query.
     *
     * @param intervalMinutes
     *            - The minutes that must pass between queries
     *
     * @return The latest known version, or the unknown sentinel if no query has resolved one
     */
    private synchronized String resolveLatestVersion(int intervalMinutes) {
        // Created by the first check, so nothing it needs is loaded during the launch
        if (versionRetriever == null) {
            versionRetriever = new VersionRetriever();
            loadOutcome();
        }

        if (isQueryDue(intervalMinutes)) {
            queryLatestVersion();
        }

        return latestVersion;
    }

    /**
     * Loads the outcome of the last query. A missing or malformed file counts as never having queried.
     */
    private void loadOutcome() {
        if (!Files.exists(OUTCOME_FILE_PATH)) {
            return;
        }

        Properties outcome = new Properties();

        try (InputStream outcomeStream = Files.newInputStream(OUTCOME_FILE_PATH)) {
            outcome.load(outcomeStream);

            long savedQueryMillis = Long.parseLong(outcome.getProperty(LAST_QUERY_PROPERTY));
            long savedWaitUntilMillis = Long.parseLong(outcome.getProperty(WAIT_UNTIL_PROPERTY));

            // Assigned only once both times are read, so a malformed file leaves no part of its outcome behind
            lastQueryMillis = savedQueryMillis;
            waitUntilMillis = savedWaitUntilMillis;
            lastQueryConnected = Boolean.parseBoolean(outcome.getProperty(LAST_QUERY_CONNECTED_PROPERTY));
            setLatestVersion(VersionRetriever.sanitizeVersion("v" + outcome.getProperty(LATEST_VERSION_PROPERTY)));
        } catch (IOException | IllegalArgumentException e) {
            e.printStackTrace();
        }
    }

    /**
     * Determines whether enough time has passed since the last query, and since any time GitHub asked to wait for.
     *
     * @param intervalMinutes
     *            - The minutes that must pass between queries
     *
     * @return True if a query may be sent now, otherwise false
     */
    private boolean isQueryDue(int intervalMinutes) {
        long currentMillis = System.currentTimeMillis();

        // Rounded to whole minutes, so a timer that fires a moment early does not skip to its next turn
        long minutesSinceQuery = Math.round((double) (currentMillis - lastQueryMillis) / MILLIS_PER_MINUTE);

        // A query in the future means the clock was set back since, so the saved times no longer mean anything
        if (minutesSinceQuery < 0) {
            return true;
        }

        return currentMillis >= waitUntilMillis
                && minutesSinceQuery >= (lastQueryConnected ? intervalMinutes : RECHECK_MINUTES);
    }

    /**
     * Queries GitHub and saves the outcome. A query that resolves no version leaves the last known version in place.
     */
    private void queryLatestVersion() {
        lastQueryMillis = System.currentTimeMillis();
        versionRetriever.queryLatestVersion();

        lastQueryConnected = versionRetriever.isConnected();
        waitUntilMillis = System.currentTimeMillis() + versionRetriever.getRequestedWaitSeconds() * 1000;

        if (!VersionRetriever.UNKNOWN_VERSION.equals(versionRetriever.getLatestVersion())) {
            setLatestVersion(versionRetriever.getLatestVersion());
        }

        saveOutcome();
    }

    /**
     * Sets the latest known version and whether it is newer than this one.
     *
     * @param latestVersion
     *            - The latest known version
     */
    private void setLatestVersion(String latestVersion) {
        this.latestVersion = latestVersion;

        updateAvailable = isNewerVersion(latestVersion, VersionRetriever.getVersion());
    }

    /**
     * Saves the outcome of the last query. A failed save only means the next launch may query sooner.
     */
    private void saveOutcome() {
        Properties outcome = new Properties();
        outcome.setProperty(LAST_QUERY_PROPERTY, Long.toString(lastQueryMillis));
        outcome.setProperty(LAST_QUERY_CONNECTED_PROPERTY, Boolean.toString(lastQueryConnected));
        outcome.setProperty(WAIT_UNTIL_PROPERTY, Long.toString(waitUntilMillis));
        outcome.setProperty(LATEST_VERSION_PROPERTY, latestVersion);

        try {
            Files.createDirectories(OUTCOME_FILE_PATH.getParent());

            try (OutputStream outcomeStream = Files.newOutputStream(OUTCOME_FILE_PATH)) {
                outcome.store(outcomeStream, null);
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

}
