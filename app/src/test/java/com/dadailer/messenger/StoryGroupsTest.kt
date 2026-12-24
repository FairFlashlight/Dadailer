package com.dadailer.messenger

import com.dadailer.messenger.model.*
import org.junit.Test

class StoryGroupsTest {
    @Test fun activeStoriesAreGroupedByAuthorAndOrdered() {
        val now = STORY_LIFETIME + 100_000L
        val info = Attachment("story.jpg", "image/jpeg", 100, 1)
        fun story(id: String, owner: String, age: Long) = Story(id, owner, now-age, "photo", info)
        val own = story("own", "me", 9000)
        val first = story("first", "friend", 8000)
        val second = story("second", "friend", 1000)
        val other = story("other", "other", 2000)
        val expired = story("expired", "friend", STORY_LIFETIME)
        val groups = storyGroups(listOf(second, expired, own, other, first, second), now, "me")
        check(groups.map { group -> group.map { it.id } } == listOf(listOf("own"), listOf("first", "second"), listOf("other")))
        check(storyGroups(emptyList(), now, "me").isEmpty())
        check(storyGroups(listOf(expired), now, "me").isEmpty())
    }
}
