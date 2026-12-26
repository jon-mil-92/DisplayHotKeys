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
package com.dhk.settings;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Reads and writes an ini file, keeping its sections and options in file order so a write changes only what was put. It
 * records the file's size and last-write time, so a file that has not changed on disk is never parsed again.
 *
 * @author Jonathan R. Miller
 */
public class IniFile {

    private Path path;
    private LinkedHashMap<String, LinkedHashMap<String, String>> sections;
    private FileTime lastModifiedTime;
    private long size;
    private String writtenText;

    /**
     * Thread writing the files that have saves pending, or null while none do. It is started by the first save after an
     * idle period and ends once every pending save is written.
     */
    private static Thread settingsWriter;

    /**
     * File whose save the writer is putting on disk right now, or null between writes.
     */
    private static IniFile writingFile;

    /**
     * Lock that guards every save handed to the writer, each file's recorded attributes, and the writer itself.
     */
    private static final Object WRITE_LOCK = new Object();

    /**
     * Newest text of each file with a save the writer has not started yet. A later save replaces the text, so only the
     * newest one is written when saves arrive faster than the disk takes them.
     */
    private static final LinkedHashMap<IniFile, String> PENDING_TEXTS = new LinkedHashMap<>();

    /**
     * Name of the thread that writes saved files, which identifies it in recordings and thread dumps.
     */
    private static final String SETTINGS_WRITER_THREAD_NAME = "dhk-settings-write";

    /**
     * Name of the shutdown hook thread that waits for the writer, which identifies it in thread dumps.
     */
    private static final String SETTINGS_WRITE_FLUSH_THREAD_NAME = "dhk-settings-write-flush";

    /**
     * Line ending written after every line, which is the Windows convention so the file reads well in any editor.
     */
    private static final String LINE_SEPARATOR = "\r\n";

    /**
     * Character that separates an option's key from its value.
     */
    private static final char ASSIGNMENT_OPERATOR = '=';

    /**
     * Text written between an option's key and its value, which spaces the operator out for readability.
     */
    private static final String SPACED_ASSIGNMENT = " = ";

    /**
     * Character that opens a section header.
     */
    private static final char SECTION_START = '[';

    /**
     * Character that closes a section header.
     */
    private static final char SECTION_END = ']';

    /**
     * Character that starts a comment line, which a user may add by hand and which is skipped on read.
     */
    private static final char SEMICOLON_COMMENT = ';';

    /**
     * Alternative character that starts a comment line, which a user may add by hand and which is skipped on read.
     */
    private static final char HASH_COMMENT = '#';

    /**
     * Mark some editors place at the start of a UTF-8 file, which is skipped rather than read as part of the text.
     */
    private static final char BYTE_ORDER_MARK = '\uFEFF';

    /**
     * Size recorded while the file does not exist, which no real file can have.
     */
    private static final long MISSING_FILE_SIZE = -1;

    /**
     * Characters reserved beyond the last file size when a write rebuilds the text, so a few longer values never make
     * the buffer copy itself.
     */
    private static final int WRITE_CAPACITY_MARGIN = 256;

    static {
        // An exit waits for the writer, so a change saved just before the application closes is never lost
        Runtime.getRuntime().addShutdownHook(new Thread(IniFile::awaitWrites, SETTINGS_WRITE_FLUSH_THREAD_NAME));
    }

    /**
     * Constructor for the {@link IniFile} class.
     *
     * @param path
     *            - The path of the ini file
     */
    private IniFile(Path path) {
        this.path = path;
        sections = new LinkedHashMap<>();
        size = MISSING_FILE_SIZE;
    }

    /**
     * Loads the ini file at the given path, treating a missing file as an empty one.
     *
     * @param path
     *            - The path of the ini file
     *
     * @return The loaded ini file
     *
     * @throws IOException
     *             If the file exists but cannot be read
     */
    public static IniFile load(Path path) throws IOException {
        IniFile iniFile = new IniFile(path);

        // The attributes are recorded before the read, so an edit made during the read still counts as a change
        if (iniFile.recordAttributes()) {
            iniFile.parse(new String(Files.readAllBytes(path), StandardCharsets.UTF_8));
        }

        return iniFile;
    }

    /**
     * Determines whether the file still has the size and last-write time it had when it was last loaded or written, so
     * a file edited by hand since then is read again. A save the disk has not received yet also counts as current.
     *
     * @return True if the file is unchanged or a save is still being written, otherwise false
     */
    public boolean isCurrent() {
        synchronized (WRITE_LOCK) {
            // This copy holds changes the disk does not have yet, so reading the file again would lose them
            if (PENDING_TEXTS.containsKey(this) || writingFile == this) {
                return true;
            }

            return matchesRecordedAttributes();
        }
    }

    /**
     * Gets the value of an option.
     *
     * @param section
     *            - The section that holds the option
     * @param key
     *            - The key of the option
     *
     * @return The value of the option, or null if the section or option is missing
     */
    public String get(String section, String key) {
        LinkedHashMap<String, String> options = sections.get(section);

        return options == null ? null : options.get(key);
    }

    /**
     * Gets the value of an option as an integer.
     *
     * @param section
     *            - The section that holds the option
     * @param key
     *            - The key of the option
     *
     * @return The value of the option, or 0 if the section or option is missing
     */
    public int getInt(String section, String key) {
        String value = get(section, key);

        return value == null ? 0 : Integer.parseInt(value);
    }

    /**
     * Gets the value of an option as a boolean.
     *
     * @param section
     *            - The section that holds the option
     * @param key
     *            - The key of the option
     *
     * @return True if the option holds "true" in any letter case, otherwise false
     */
    public boolean getBoolean(String section, String key) {
        return Boolean.parseBoolean(get(section, key));
    }

    /**
     * Gets every option of a section.
     *
     * @param section
     *            - The name of the section
     *
     * @return The options of the section by key, or null if the section is missing
     */
    public Map<String, String> getSection(String section) {
        return sections.get(section);
    }

    /**
     * Gets the name of every section, in file order.
     *
     * @return The names of the sections
     */
    public Set<String> getSectionNames() {
        return sections.keySet();
    }

    /**
     * Sets the value of an option, adding the section and the option when either is missing. A replaced option keeps
     * its place in the file.
     *
     * @param section
     *            - The section that holds the option
     * @param key
     *            - The key of the option
     * @param value
     *            - The new value of the option
     */
    public void put(String section, String key, String value) {
        getOrAddSection(section).put(key, value);
    }

    /**
     * Sets the value of an option to an integer, adding the section and the option when either is missing.
     *
     * @param section
     *            - The section that holds the option
     * @param key
     *            - The key of the option
     * @param value
     *            - The new value of the option
     */
    public void put(String section, String key, int value) {
        put(section, key, Integer.toString(value));
    }

    /**
     * Sets the value of an option to a boolean, adding the section and the option when either is missing.
     *
     * @param section
     *            - The section that holds the option
     * @param key
     *            - The key of the option
     * @param value
     *            - The new value of the option
     */
    public void put(String section, String key, boolean value) {
        put(section, key, Boolean.toString(value));
    }

    /**
     * Saves every section and option to the file on a background thread, so the caller never waits on the disk. The
     * text is taken now, and only the newest text is written when saves arrive faster than the disk takes them.
     */
    public void store() {
        synchronized (WRITE_LOCK) {
            PENDING_TEXTS.put(this, formatText());

            if (settingsWriter != null) {
                return;
            }

            settingsWriter = new Thread(IniFile::writePendingTexts, SETTINGS_WRITER_THREAD_NAME);

            // The shutdown hook waits for the writer, so the writer itself never has to hold an exit up
            settingsWriter.setDaemon(true);
            settingsWriter.start();
        }
    }

    /**
     * Writes every section and option to another file, replacing its contents. The caller waits for the disk, so it can
     * tell the user whether the file was written.
     *
     * @param exportPath
     *            - The path of the file to write
     *
     * @throws IOException
     *             If the file cannot be written
     */
    public void exportTo(Path exportPath) throws IOException {
        Files.writeString(exportPath, formatText());
    }

    /**
     * Builds the text of the file from every section and option.
     *
     * @return The text of the file
     */
    private String formatText() {
        StringBuilder text = new StringBuilder((int) Math.max(size, 0) + WRITE_CAPACITY_MARGIN);

        for (Map.Entry<String, LinkedHashMap<String, String>> section : sections.entrySet()) {
            text.append(SECTION_START).append(section.getKey()).append(SECTION_END).append(LINE_SEPARATOR);

            for (Map.Entry<String, String> option : section.getValue().entrySet()) {
                text.append(option.getKey()).append(SPACED_ASSIGNMENT).append(option.getValue()).append(LINE_SEPARATOR);
            }

            // A blank line sets each section apart from the next
            text.append(LINE_SEPARATOR);
        }

        return text.toString();
    }

    /**
     * Writes the pending text of each file until none is left, then lets a later save start a new writer.
     */
    private static void writePendingTexts() {
        while (true) {
            IniFile iniFile;
            String text;

            synchronized (WRITE_LOCK) {
                Iterator<Map.Entry<IniFile, String>> pendingTexts = PENDING_TEXTS.entrySet().iterator();

                if (!pendingTexts.hasNext()) {
                    settingsWriter = null;

                    // The shutdown hook may be waiting for the last write to finish
                    WRITE_LOCK.notifyAll();

                    return;
                }

                Map.Entry<IniFile, String> pendingText = pendingTexts.next();
                pendingTexts.remove();

                iniFile = pendingText.getKey();
                text = pendingText.getValue();
                writingFile = iniFile;
            }

            iniFile.write(text);
        }
    }

    /**
     * Writes the given text to the file unless the file already holds it, then records the file's new attributes. A
     * failed write is reported, and the in-memory copy stays current so the next save tries again.
     *
     * @param text
     *            - The text of the file to write
     */
    private void write(String text) {
        try {
            // A file edited by hand since the last write is written again even when the text has not changed
            if (!text.equals(writtenText) || !matchesRecordedAttributes()) {
                writeText(text);
                writtenText = text;
            }
        } catch (IOException e) {
            // The file may hold anything after a failed write, so the next save must never be skipped as unchanged
            writtenText = null;

            e.printStackTrace();
        }

        try {
            recordAttributes();
        } catch (IOException e) {
            e.printStackTrace();
        }

        synchronized (WRITE_LOCK) {
            writingFile = null;
        }
    }

    /**
     * Replaces the contents of the file with the given text in a single write call, creating the file's folder when it
     * is missing. One call means one wait when Windows holds file writes, which it can do for seconds after login.
     *
     * @param text
     *            - The text of the file to write
     *
     * @throws IOException
     *             If the file cannot be written
     */
    private void writeText(String text) throws IOException {
        ByteBuffer textBytes = ByteBuffer.wrap(text.getBytes(StandardCharsets.UTF_8));

        try (FileChannel fileChannel = openForWrite()) {
            // A channel may write fewer bytes than asked, so the rest are written until none remain
            while (textBytes.hasRemaining()) {
                fileChannel.write(textBytes);
            }
        }
    }

    /**
     * Opens the file for a write that replaces its contents, creating the file and its folder when they are missing.
     *
     * @return The channel that writes the file
     *
     * @throws IOException
     *             If the file cannot be opened
     */
    private FileChannel openForWrite() throws IOException {
        try {
            return FileChannel.open(path, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.WRITE);
        } catch (NoSuchFileException _) {
            // Only a missing folder fails the open this way, so the folder is created only when it is needed
            Files.createDirectories(path.getParent());

            return FileChannel.open(path, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.WRITE);
        }
    }

    /**
     * Waits until the writer has written every pending save, which the shutdown hook runs so an exit loses no save.
     */
    private static void awaitWrites() {
        synchronized (WRITE_LOCK) {
            while (settingsWriter != null) {
                try {
                    WRITE_LOCK.wait();
                } catch (InterruptedException _) {
                    Thread.currentThread().interrupt();

                    return;
                }
            }
        }
    }

    /**
     * Gets the options of a section, adding the section when it is missing.
     *
     * @param section
     *            - The name of the section
     *
     * @return The options of the section by key
     */
    private LinkedHashMap<String, String> getOrAddSection(String section) {
        return sections.computeIfAbsent(section, _ -> new LinkedHashMap<>());
    }

    /**
     * Records the file's current size and last-write time, which {@link #isCurrent()} compares against.
     *
     * @return True if the file exists, otherwise false
     *
     * @throws IOException
     *             If the attributes of an existing file cannot be read
     */
    private boolean recordAttributes() throws IOException {
        BasicFileAttributes attributes = readAttributes();

        synchronized (WRITE_LOCK) {
            lastModifiedTime = attributes == null ? null : attributes.lastModifiedTime();
            size = attributes == null ? MISSING_FILE_SIZE : attributes.size();
        }

        return attributes != null;
    }

    /**
     * Determines whether the file on disk still has the size and last-write time recorded for it.
     *
     * @return True if the file is unchanged, otherwise false
     */
    private boolean matchesRecordedAttributes() {
        try {
            BasicFileAttributes attributes = readAttributes();

            if (attributes == null) {
                return size == MISSING_FILE_SIZE;
            }

            return attributes.size() == size && attributes.lastModifiedTime().equals(lastModifiedTime);
        } catch (IOException _) {
            return false;
        }
    }

    /**
     * Reads the file's attributes, treating a missing file as having none.
     *
     * @return The file's attributes, or null if the file does not exist
     *
     * @throws IOException
     *             If the attributes of an existing file cannot be read
     */
    private BasicFileAttributes readAttributes() throws IOException {
        try {
            return Files.readAttributes(path, BasicFileAttributes.class);
        } catch (NoSuchFileException _) {
            return null;
        }
    }

    /**
     * Reads every section and option from the file's text in a single pass, which allocates strings only for the
     * section names, keys, and values.
     *
     * @param text
     *            - The text of the file
     */
    private void parse(String text) {
        LinkedHashMap<String, String> options = null;
        int lineStart = !text.isEmpty() && text.charAt(0) == BYTE_ORDER_MARK ? 1 : 0;

        while (lineStart < text.length()) {
            int lineEnd = text.indexOf('\n', lineStart);

            if (lineEnd == -1) {
                lineEnd = text.length();
            }

            int start = skipLeadingSpace(text, lineStart, lineEnd);
            int end = skipTrailingSpace(text, start, lineEnd);

            if (start < end) {
                options = parseLine(text, start, end, options);
            }

            lineStart = lineEnd + 1;
        }
    }

    /**
     * Reads one trimmed, non-empty line into the sections. Comments, lines without an operator, and options above the
     * first section header are skipped.
     *
     * @param text
     *            - The text of the file
     * @param start
     *            - The index of the line's first character
     * @param end
     *            - The index just past the line's last character
     * @param options
     *            - The options of the section the line belongs to, or null above the first section header
     *
     * @return The options of the section the next line belongs to
     */
    private LinkedHashMap<String, String> parseLine(String text, int start, int end,
            LinkedHashMap<String, String> options) {
        char firstCharacter = text.charAt(start);

        if (firstCharacter == SECTION_START) {
            // A header whose closing bracket was deleted by hand still names its section
            int nameEnd = text.charAt(end - 1) == SECTION_END ? end - 1 : end;

            return getOrAddSection(trimmedSubstring(text, start + 1, nameEnd));
        }

        if (options == null || firstCharacter == SEMICOLON_COMMENT || firstCharacter == HASH_COMMENT) {
            return options;
        }

        int operatorIndex = text.indexOf(ASSIGNMENT_OPERATOR, start, end);

        if (operatorIndex != -1) {
            options.put(trimmedSubstring(text, start, operatorIndex), trimmedSubstring(text, operatorIndex + 1, end));
        }

        return options;
    }

    /**
     * Copies the given range of the text without its leading and trailing whitespace.
     *
     * @param text
     *            - The text to copy from
     * @param start
     *            - The index of the range's first character
     * @param end
     *            - The index just past the range's last character
     *
     * @return The trimmed copy of the range
     */
    private static String trimmedSubstring(String text, int start, int end) {
        int trimmedStart = skipLeadingSpace(text, start, end);

        return text.substring(trimmedStart, skipTrailingSpace(text, trimmedStart, end));
    }

    /**
     * Finds the first character in the given range that is not whitespace, using the same test as {@link String#trim()}
     * so a carriage return counts as whitespace.
     *
     * @param text
     *            - The text to search
     * @param start
     *            - The index of the range's first character
     * @param end
     *            - The index just past the range's last character
     *
     * @return The index of the first non-whitespace character, or the end when there is none
     */
    private static int skipLeadingSpace(String text, int start, int end) {
        int firstNonSpace = start;

        while (firstNonSpace < end && text.charAt(firstNonSpace) <= ' ') {
            firstNonSpace++;
        }

        return firstNonSpace;
    }

    /**
     * Finds the end of the given range once its trailing whitespace is dropped, using the same test as
     * {@link String#trim()} so a carriage return counts as whitespace.
     *
     * @param text
     *            - The text to search
     * @param start
     *            - The index of the range's first character
     * @param end
     *            - The index just past the range's last character
     *
     * @return The index just past the last non-whitespace character, or the start when there is none
     */
    private static int skipTrailingSpace(String text, int start, int end) {
        int trimmedEnd = end;

        while (trimmedEnd > start && text.charAt(trimmedEnd - 1) <= ' ') {
            trimmedEnd--;
        }

        return trimmedEnd;
    }

}
