package com.dadailer.messenger

import com.dadailer.messenger.ui.Translations
import org.junit.Test

class TranslationsTest {
    @Test fun switchesLanguageAndFormatsArguments() {
        check(Translations.render("Настройки", false) == "Настройки")
        check(Translations.render("Настройки", true) == "Settings")
        check(Translations.render("Участники ({0}/5)", true, 3) == "Members (3/5)")
        check(Translations.render("Участники ({0}/5)", false, 3) == "Участники (3/5)")
        check(Translations.render("Найдено: {0} · просмотрено: {1}", true, 2, 15) == "Found: 2 · scanned: 15")
        check(Translations.render("Ответ: {0}", true, "Иван {0}") == "Reply: Иван {0}")
        check(Translations.render("Файл: {0}", true, "документ.pdf") == "File: документ.pdf")
        check(Translations.render("unknown", true) == "unknown")
    }
}
