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

/**
 * The Display Hot Keys application, which the build links into its own runtime so the class archive holds every class
 * it can load and never depends on a jar's timestamp.
 *
 * @author Jonathan R. Miller
 */
module com.dhk {
    requires java.desktop;
    requires java.net.http;
    requires com.formdev.flatlaf;
    requires com.formdev.flatlaf.extras;

    // FlatLaf Extras draws the SVG icons with jsvg but only requires it optionally, which never adds it at launch
    requires com.github.weisj.jsvg;

    // FlatLaf finds the theme files and Swing creates the label UI by reflection, so both need it open to every module
    opens com.dhk.theme;
}
