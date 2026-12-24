package com.dadailer.messenger

import com.dadailer.messenger.model.*
import org.junit.Test

class HistorySearchTest {
@Test fun searchAndMediaRegression() {
    var count = 0
    fun test(value: Boolean) { check(value); count++ }
    val text = Message("a", "me", "Привет! https://example.com/a, www.example.org.", 1, false, false)
    val photo = Message("p", "other", "", 2, false, false, "photo", byteArrayOf(1))
    val voice = Message("v", "other", "", 3, false, false, "voice", byteArrayOf(2))
    test(messageLinks(text.text) == listOf("https://example.com/a", "https://www.example.org"))
    test(messageLinks("нет ссылок").isEmpty())
    test(messageLinks("https://example.com https://example.com").size == 1)
    test(messageLinks("FTP://example.com").isEmpty())
    test(historyMatches(text,"Поиск","ПРИВЕТ","Вы"))
    test(historyMatches(text,"Поиск","Вы","Вы"))
    test(!historyMatches(text,"Поиск","пока","Вы"))
    test(historyMatches(text,"Ссылки","example.org","Вы"))
    test(!historyMatches(photo,"Ссылки","","Друг"))
    test(historyMatches(photo,"Фотографии","","Друг"))
    test(!historyMatches(photo.copy(media=null),"Фотографии","","Друг"))
    test(historyMatches(voice,"Голосовые","","Друг"))
    test(!historyMatches(voice,"Фотографии","","Друг"))
    test(historyMatches(voice,"Поиск","голосовое","Друг"))
    test(historyMatches(text.copy(reply="Старое сообщение"),"Поиск","старое","Вы"))
    val group = Chat("g", listOf("me","other","third"), "", 0, "Группа")
    val direct = Chat("d", listOf("me","other"), "", 0)
    val other = Chat("g2", listOf("me","third","fourth"), "", 0, "Другая")
    test(commonGroups(listOf(group,direct,other),"me","other") == listOf(group))
    test(commonGroups(listOf(group,direct,other),"me","unknown").isEmpty())
    test(messageRows(listOf(photo.copy(albumId="x",albumIndex=1),photo.copy(id="p2",albumId="x",albumIndex=0)),emptySet()).single().messages.map{it.id} == listOf("p2","p"))
    test(messageRows(listOf(photo,voice),setOf("p")).single().first == voice)
    check(count == 19)
}
}
