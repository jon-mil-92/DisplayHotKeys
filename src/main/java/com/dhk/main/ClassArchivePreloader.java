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
package com.dhk.main;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Reads the class archive once per launch on a background thread, so the classes that startup and every first use need
 * come from memory instead of a disk that is still cold after a restart.
 *
 * @author Jonathan R. Miller
 */
public class ClassArchivePreloader {

    /**
     * System property holding the path of the class archive, which only the packaged launcher sets.
     */
    private static final String CLASS_ARCHIVE_PROPERTY = "dhk.classArchive";

    /**
     * Name of the thread that reads the class archive, which identifies it in recordings and thread dumps.
     */
    private static final String CLASS_ARCHIVE_PRELOAD_THREAD_NAME = "dhk-class-archive-preload";

    /**
     * Size in bytes of each read, large enough that the whole archive takes only a few hundred sequential reads.
     */
    private static final int READ_SIZE_BYTES = 1024 * 1024;

    /**
     * Default constructor for the {@link ClassArchivePreloader} class.
     */
    public ClassArchivePreloader() {
    }

    /**
     * Starts reading the class archive from start to finish on a background thread. The JVM maps the archive and reads
     * a page only when a class on it is first used, so reading it ahead leaves every page in the file cache.
     */
    public static void startPreload() {
        String classArchivePath = System.getProperty(CLASS_ARCHIVE_PROPERTY);

        // Only the packaged application has an archive, so a run from the IDE reads nothing
        if (classArchivePath == null) {
            return;
        }

        Thread archivePreloader = new Thread(() -> {
            ByteBuffer readBuffer = ByteBuffer.allocateDirect(READ_SIZE_BYTES);

            try (FileChannel archiveChannel = FileChannel.open(Path.of(classArchivePath), StandardOpenOption.READ)) {
                // The bytes are thrown away, since only the file cache the reads leave behind is wanted
                while (archiveChannel.read(readBuffer) != -1) {
                    readBuffer.clear();
                }
            } catch (IOException e) {
                e.printStackTrace();
            }
        }, CLASS_ARCHIVE_PRELOAD_THREAD_NAME);

        archivePreloader.setDaemon(true);
        archivePreloader.start();
    }

}
