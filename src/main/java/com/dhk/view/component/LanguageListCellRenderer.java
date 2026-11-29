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
package com.dhk.view.component;

import java.awt.Component;
import java.awt.Font;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.font.TextAttribute;
import java.util.EnumMap;
import java.util.Map;

import javax.swing.DefaultListCellRenderer;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.SwingConstants;
import javax.swing.UIManager;

import com.dhk.localization.Language;

/**
 * Draws each language's name centered and in the font the app uses for that language. The list's own font has no glyphs
 * for scripts such as Chinese, Japanese, and Korean, so Java would otherwise search other fonts for them and read each
 * of those font files from disk the first time.
 *
 * @author Jonathan R. Miller
 */
public class LanguageListCellRenderer extends DefaultListCellRenderer {

    private Map<Language, Font> languageFonts;
    private Font languageFontsSource;
    private Font itemFont;

    /**
     * Name of the thread that preloads the language fonts, which identifies it in recordings and thread dumps.
     */
    private static final String FONT_PRELOAD_THREAD_NAME = "dhk-language-font-preload";

    /**
     * Look and feel key of the font combo boxes are given, which the drop-down list of the language combo box shares.
     */
    private static final String COMBO_BOX_FONT_KEY = "ComboBox.font";

    /**
     * Serialization version of the {@link LanguageListCellRenderer} class.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Default constructor for the {@link LanguageListCellRenderer} class.
     */
    public LanguageListCellRenderer() {
        languageFonts = new EnumMap<>(Language.class);
        setHorizontalAlignment(SwingConstants.CENTER);
    }

    @Override
    public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected,
            boolean cellHasFocus) {
        super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);

        itemFont = value instanceof Language language ? getLanguageFont(language, list.getFont()) : null;

        return this;
    }

    @Override
    public Font getFont() {
        // The combo box sets its own font on each item it measures or shows, which would bring the fallback fonts back
        return itemFont != null ? itemFont : super.getFont();
    }

    /**
     * Gets the list's font in the family of the given language's font, keeping its size and style.
     *
     * @param language
     *            - The language whose name is drawn
     * @param listFont
     *            - The font of the list the name is drawn in
     *
     * @return The font that draws the language's name
     */
    private Font getLanguageFont(Language language, Font listFont) {
        // A scale or theme change gives the list a new font, so the fonts made from the old one are made again
        if (!listFont.equals(languageFontsSource)) {
            languageFonts.clear();
            languageFontsSource = listFont;
        }

        Font languageFont = languageFonts.get(language);

        if (languageFont == null) {
            languageFont = deriveLanguageFont(listFont, language);
            languageFonts.put(language, languageFont);
        }

        return languageFont;
    }

    /**
     * Loads the glyphs of every language's name on a background thread, once per launch, so the first "Additional
     * Settings" dialog finds them loaded instead of reading the font files on the event dispatching thread.
     *
     * @param windowComponent
     *            - A component of the window the dialog opens over, whose display scale and text antialiasing the
     *            dialog's names are drawn with
     */
    public static void preloadLanguageFonts(JComponent windowComponent) {
        Font comboBoxFont = UIManager.getFont(COMBO_BOX_FONT_KEY);

        // A glyph is loaded per font size and rendering context, so the names are loaded in the ones the dialog uses
        FontRenderContext windowRenderContext = windowComponent.getFontMetrics(comboBoxFont).getFontRenderContext();

        // The drop-down list measures the names before it is in a window, which leaves out the display scale
        FontRenderContext unscaledRenderContext = new FontRenderContext(null, windowRenderContext.getAntiAliasingHint(),
                windowRenderContext.getFractionalMetricsHint());

        FontRenderContext[] renderContexts = {windowRenderContext, unscaledRenderContext};

        Thread fontPreloader = new Thread(() -> {
            Language[] languages = Language.values();

            // The pixel bounds of a name's glyphs need their metrics and images, which read the font file
            for (int languageIndex = 0; languageIndex < languages.length; languageIndex++) {
                Language language = languages[languageIndex];
                Font languageFont = deriveLanguageFont(comboBoxFont, language);

                for (int contextIndex = 0; contextIndex < renderContexts.length; contextIndex++) {
                    FontRenderContext renderContext = renderContexts[contextIndex];
                    GlyphVector nameGlyphs = languageFont.createGlyphVector(renderContext, language.toString());

                    nameGlyphs.getPixelBounds(renderContext, 0, 0);
                }
            }
        }, FONT_PRELOAD_THREAD_NAME);

        fontPreloader.setDaemon(true);
        fontPreloader.start();
    }

    /**
     * Derives the given font in the family of the given language's font, keeping its size and style.
     *
     * @param font
     *            - The font to derive from
     * @param language
     *            - The language whose font family is used
     *
     * @return The font that draws the language's name
     */
    private static Font deriveLanguageFont(Font font, Language language) {
        return font.deriveFont(Map.of(TextAttribute.FAMILY, language.getFontFamily()));
    }

}
