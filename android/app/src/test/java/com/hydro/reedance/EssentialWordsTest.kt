package com.hydro.reedance

import com.hydro.reedance.data.*
import com.hydro.reedance.domain.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class EssentialWordsTest {
    private val book by lazy {
        val asset = listOf("src/main/assets", "app/src/main/assets", "android/app/src/main/assets")
            .map { File(it, EssentialWordsAsset) }.first { it.exists() }
        parseEssentialWords(asset.readText())
    }

    @Test fun fortyTwoLessonsOfTwelveWords() {
        assertEquals(42, book.lessons.size)
        assertEquals(504, book.wordCount)
        assertEquals((1..42).toList(), book.lessons.map { it.number })
        assertEquals(listOf("B1", "B2", "C1"), book.levels.map { it.first })
        book.lessons.forEach { lesson ->
            assertEquals(12, lesson.words.size)
            assertEquals(12, lesson.sentences.size)
            assertTrue(lesson.storyPages.flatten().size >= 20)
            assertEquals("en", lesson.source.s("targetLanguage"))
        }
        assertEquals("abandon", book.lessons.first().words.first().s("lemma"))
    }

    @Test fun everyAuthoredQuestionCanBePractised() {
        book.lessons.forEach { lesson ->
            assertEquals(lesson.songId, 15, lesson.questions.size)
            val types = lesson.questions.map { it.question.s("type") }.toSet()
            assertEquals(lesson.songId, setOf("choice", "match", "typing", "order"), types)
            lesson.questions.filter { it.question.s("type") == "order" }.forEach { assertTrue(it.orderMeaningFa.orEmpty().isNotBlank()) }
        }
        val typing = book.lessons.first().questions.first { it.question.s("type") == "typing" }.question
        assertTrue(grade(typing, typing.strings("accepted").take(1), "en-US").correct)
        assertTrue(!grade(typing, listOf("zzz"), "en-US").correct)
    }

    @Test fun allFiveHundredFourWordsGoToSpellPad() {
        val words = book.spellingWords()
        assertEquals(504, words.size)
        assertEquals(504, words.distinctWords().size)
        val first = words.first()
        assertEquals("504-words-lesson-01|en:abandon", first.key)
        assertEquals("504 · Lesson 01", first.songTitle)
        assertTrue(first.translationFa.isNotBlank())
        assertTrue(words.all { spellingBlanks(it.word, 7).isNotEmpty() })
    }

    @Test fun coreWordsAreMarkedInTheStoryAndTappedWordsHaveMeanings() {
        book.lessons.forEach { lesson ->
            val storyTokens = lesson.storyPages.flatten().flatMap { it.a("tokens") }
            // Every core word appears in its lesson's story (shown bold and blue).
            assertEquals(lesson.songId, lesson.coreIds, storyTokens.filter(lesson::isCore).map { it.s("lexemeId") }.toSet())
            (lesson.sentences + lesson.storyPages.flatten()).forEach { line ->
                line.a("tokens").forEach { token ->
                    val card = lesson.tokenCard(token, line)
                    assertTrue(card.s("lemma").isNotBlank())
                    assertTrue("${lesson.songId} ${token.s("surface")}", card.s("translationFa").isNotBlank())
                }
            }
        }
        val first = book.lessons.first()
        val line = first.sentences.first()
        val abandon = line.a("tokens").first { it.s("surface") == "abandon" }
        assertTrue(first.isCore(abandon))
        assertTrue(first.tokenCard(abandon, line).has("tables")) // the full core card
        val never = line.a("tokens").first { it.s("surface") == "Never" }
        val card = first.tokenCard(never, line)
        assertEquals("never", card.s("lemma").lowercase())
        assertEquals(line.s("text"), card.obj("example").s("text"))
        assertEquals("data", tokenWord("data."))
        assertEquals("Never", tokenWord("“Never"))
    }

    @Test fun leitnerCardsOf504WordsResolveFromTheBundledLessons() {
        book.lessons.forEach { lesson ->
            assertTrue(isEssentialSongId(lesson.songId))
            // The Leitner screen finds a card's word in the lesson's teaching vocabulary, like for songs.
            lesson.words.forEach { word ->
                assertTrue(lesson.source.teachingVocabulary().any { it.s("lexemeId") == word.s("lexemeId") })
            }
        }
        assertTrue(!isEssentialSongId("selena-gomez-calm-down"))
        assertEquals("504-words-lesson-01|en:abandon", essentialWordKey("504-words-lesson-01", "en:abandon"))
    }

    @Test fun book1Of4000WordsHasThirtyUnitsWithFixedAnswerKeys() {
        val folder = listOf("src/main/assets", "app/src/main/assets", "android/app/src/main/assets")
            .map { File(it, Words4000Book1Folder) }.first { it.exists() }
        val catalog = parseWords4000Index(File(folder, "index.json").readText(), VocabBook.E4000B1)
        assertEquals(30, catalog.lessons.size)
        assertEquals(600, catalog.wordCount)
        assertEquals((1..30).toList(), catalog.lessons.map { it.number })
        assertEquals("The Amalfi Coast", catalog.lessons.first().storyTitle)
        catalog.lessons.forEach { info ->
            assertEquals(VocabBook.E4000B1, vocabBookOf(info.songId))
            assertEquals("${Words4000Book1Folder}/${info.songId}.json", vocabLessonAsset(info.songId))
            val lesson = parseVocabLesson(File(folder, "${info.songId}.json").readText())
            assertEquals(20, lesson.words.size)
            // Every authored question can be practised (10 meanings, 2 match, 2 typed blanks, 1 order), and a meaning
            // question's key points at the target word's meaning.
            assertEquals(info.songId, 15, lesson.questions.size)
            assertEquals(List(10) { "choice" } + listOf("match", "match", "typing", "typing", "order"), lesson.questions.map { it.question.s("type") })
            lesson.questions.filter { it.question.s("type") == "choice" }.forEach { q ->
                val target = lesson.words.first { it.s("lexemeId") == q.question.strings("relatedLexemeIds").first() }
                val right = q.question.a("options").first { it.s("id") == q.question.s("correctId") }
                assertTrue(info.songId, right.s("fa") == target.s("translationFa") || right.s("fa") == target.s("lemma"))
            }
            assertTrue(info.songId, !lesson.storyTitle.contains("Word Wall"))
            // Lines: every word used in its example sentence, bold and blue (a core token of that word).
            assertEquals(20, lesson.sentences.size)
            lesson.sentences.zip(lesson.words).forEach { (line, word) ->
                assertTrue(line.s("text"), !line.s("text").startsWith("The word"))
                assertTrue(line.s("text"), line.a("tokens").any { lesson.isCore(it) && it.s("lexemeId") == word.s("lexemeId") })
            }
            // Real parts of speech (the drafts said "word").
            assertTrue(lesson.words.none { it.s("partEn") == "word" })
            assertEquals(lesson.coreIds, lesson.storyPages.flatten().flatMap { it.a("tokens") }.filter(lesson::isCore).map { it.s("lexemeId") }.toSet())
        }
        assertEquals(null, vocabLessonAsset("en-4000-book1-u1"))
        val spelling = catalog.spellingWords()
        assertEquals(600, spelling.size)
        assertEquals("4000 · Book 1 · Unit 01", spelling.first().songTitle)
    }

    @Test fun book2Of4000WordsComesFromTheBook() {
        val folder = listOf("src/main/assets", "app/src/main/assets", "android/app/src/main/assets")
            .map { File(it, Words4000Book2Folder) }.first { it.exists() }
        val catalog = parseWords4000Index(File(folder, "index.json").readText(), VocabBook.E4000B2)
        assertEquals(30, catalog.lessons.size)
        assertEquals(600, catalog.wordCount)
        assertEquals("The Most Visited Country", catalog.lessons.first().storyTitle)
        catalog.lessons.forEach { info ->
            assertEquals(VocabBook.E4000B2, vocabBookOf(info.songId))
            assertEquals("${Words4000Book2Folder}/${info.songId}.json", vocabLessonAsset(info.songId))
            val lesson = parseVocabLesson(File(folder, "${info.songId}.json").readText())
            assertEquals(20, lesson.words.size)
            assertEquals(List(10) { "choice" } + listOf("match", "match", "typing", "typing", "order"), lesson.questions.map { it.question.s("type") })
            lesson.sentences.zip(lesson.words).forEach { (line, word) ->
                assertEquals(word.obj("example").s("text"), line.s("text"))
                assertTrue(line.s("text"), line.a("tokens").any { lesson.isCore(it) && it.s("lexemeId") == word.s("lexemeId") })
            }
            assertEquals(lesson.coreIds, lesson.storyPages.flatten().flatMap { it.a("tokens") }.filter(lesson::isCore).map { it.s("lexemeId") }.toSet())
        }
        assertEquals(null, vocabLessonAsset("en-4000-book2-u1"))
        val spelling = catalog.spellingWords()
        assertEquals(600, spelling.size)
        assertEquals("4000 · Book 2 · Unit 01", spelling.first().songTitle)
        assertEquals("4000 · Book 2 · Unit 07", vocabLessonLabel(VocabBook.E4000B2, 7, 0, 0))
    }

    @Test fun book3Of4000WordsComesFromTheBook() {
        val folder = listOf("src/main/assets", "app/src/main/assets", "android/app/src/main/assets")
            .map { File(it, Words4000Book3Folder) }.first { it.exists() }
        val catalog = parseWords4000Index(File(folder, "index.json").readText(), VocabBook.E4000B3)
        assertEquals(30, catalog.lessons.size)
        assertEquals(600, catalog.wordCount)
        assertEquals("The Great Pyramids Of Egypt", catalog.lessons.first().storyTitle)
        catalog.lessons.forEach { info ->
            assertEquals(VocabBook.E4000B3, vocabBookOf(info.songId))
            assertEquals("${Words4000Book3Folder}/${info.songId}.json", vocabLessonAsset(info.songId))
            val lesson = parseVocabLesson(File(folder, "${info.songId}.json").readText())
            assertEquals(20, lesson.words.size)
            assertEquals(List(10) { "choice" } + listOf("match", "match", "typing", "typing", "order"), lesson.questions.map { it.question.s("type") })
            lesson.sentences.zip(lesson.words).forEach { (line, word) ->
                assertEquals(word.obj("example").s("text"), line.s("text"))
                assertTrue(line.s("text"), line.a("tokens").any { lesson.isCore(it) && it.s("lexemeId") == word.s("lexemeId") })
            }
            assertEquals(lesson.coreIds, lesson.storyPages.flatten().flatMap { it.a("tokens") }.filter(lesson::isCore).map { it.s("lexemeId") }.toSet())
        }
        assertEquals(null, vocabLessonAsset("en-4000-book3-u1"))
        val spelling = catalog.spellingWords()
        assertEquals(600, spelling.size)
        assertEquals("4000 · Book 3 · Unit 01", spelling.first().songTitle)
        assertEquals("4000 · Book 3 · Unit 07", vocabLessonLabel(VocabBook.E4000B3, 7, 0, 0))
    }

    @Test fun book4Of4000WordsComesFromTheBook() {
        val folder = listOf("src/main/assets", "app/src/main/assets", "android/app/src/main/assets")
            .map { File(it, Words4000Book4Folder) }.first { it.exists() }
        val catalog = parseWords4000Index(File(folder, "index.json").readText(), VocabBook.E4000B4)
        assertEquals(30, catalog.lessons.size)
        assertEquals(600, catalog.wordCount)
        assertEquals("Social Media", catalog.lessons.first().storyTitle)
        catalog.lessons.forEach { info ->
            assertEquals(VocabBook.E4000B4, vocabBookOf(info.songId))
            assertEquals("${Words4000Book4Folder}/${info.songId}.json", vocabLessonAsset(info.songId))
            val lesson = parseVocabLesson(File(folder, "${info.songId}.json").readText())
            assertEquals(20, lesson.words.size)
            assertEquals(List(10) { "choice" } + listOf("match", "match", "typing", "typing", "order"), lesson.questions.map { it.question.s("type") })
            lesson.sentences.zip(lesson.words).forEach { (line, word) ->
                assertEquals(word.obj("example").s("text"), line.s("text"))
                assertTrue(line.s("text"), line.a("tokens").any { lesson.isCore(it) && it.s("lexemeId") == word.s("lexemeId") })
            }
            assertEquals(lesson.coreIds, lesson.storyPages.flatten().flatMap { it.a("tokens") }.filter(lesson::isCore).map { it.s("lexemeId") }.toSet())
        }
        assertEquals(null, vocabLessonAsset("en-4000-book4-u1"))
        val spelling = catalog.spellingWords()
        assertEquals(600, spelling.size)
        assertEquals("4000 · Book 4 · Unit 01", spelling.first().songTitle)
        assertEquals("4000 · Book 4 · Unit 07", vocabLessonLabel(VocabBook.E4000B4, 7, 0, 0))
    }

    @Test fun book5Of4000WordsComesFromTheBook() {
        val folder = listOf("src/main/assets", "app/src/main/assets", "android/app/src/main/assets")
            .map { File(it, Words4000Book5Folder) }.first { it.exists() }
        val catalog = parseWords4000Index(File(folder, "index.json").readText(), VocabBook.E4000B5)
        assertEquals(30, catalog.lessons.size)
        assertEquals(600, catalog.wordCount)
        assertEquals("The History of Chocolate", catalog.lessons.first().storyTitle)
        catalog.lessons.forEach { info ->
            assertEquals(VocabBook.E4000B5, vocabBookOf(info.songId))
            assertEquals("${Words4000Book5Folder}/${info.songId}.json", vocabLessonAsset(info.songId))
            val lesson = parseVocabLesson(File(folder, "${info.songId}.json").readText())
            assertEquals(20, lesson.words.size)
            assertEquals(List(10) { "choice" } + listOf("match", "match", "typing", "typing", "order"), lesson.questions.map { it.question.s("type") })
            lesson.sentences.zip(lesson.words).forEach { (line, word) ->
                assertEquals(word.obj("example").s("text"), line.s("text"))
                assertTrue(line.s("text"), line.a("tokens").any { lesson.isCore(it) && it.s("lexemeId") == word.s("lexemeId") })
            }
            assertEquals(lesson.coreIds, lesson.storyPages.flatten().flatMap { it.a("tokens") }.filter(lesson::isCore).map { it.s("lexemeId") }.toSet())
        }
        assertEquals(null, vocabLessonAsset("en-4000-book5-u1"))
        val spelling = catalog.spellingWords()
        // All 600 words are in the data (wordCount above), but Unit 19's "etc." is the one lemma SpellPad cannot ask
        // (spellingText allows only letters, spaces, apostrophes and hyphens; the book writes it with its full stop).
        val etc = catalog.lessons.single { it.number == 19 }.words.single { it.s("lemma") == "etc." }
        assertEquals("en:etc.", etc.s("lexemeId"))
        assertEquals(null, spellingText("etc."))
        assertEquals(599, spelling.size)
        assertTrue(spelling.none { it.lexemeId == "en:etc." })
        assertEquals("4000 · Book 5 · Unit 01", spelling.first().songTitle)
        assertEquals("4000 · Book 5 · Unit 07", vocabLessonLabel(VocabBook.E4000B5, 7, 0, 0))
    }

    @Test fun book6Of4000WordsComesFromTheBook() {
        val folder = listOf("src/main/assets", "app/src/main/assets", "android/app/src/main/assets")
            .map { File(it, Words4000Book6Folder) }.first { it.exists() }
        val catalog = parseWords4000Index(File(folder, "index.json").readText(), VocabBook.E4000B6)
        assertEquals(30, catalog.lessons.size)
        assertEquals(600, catalog.wordCount)
        assertEquals("Environment Over Convenience", catalog.lessons.first().storyTitle)
        catalog.lessons.forEach { info ->
            assertEquals(VocabBook.E4000B6, vocabBookOf(info.songId))
            assertEquals("${Words4000Book6Folder}/${info.songId}.json", vocabLessonAsset(info.songId))
            val lesson = parseVocabLesson(File(folder, "${info.songId}.json").readText())
            assertEquals(20, lesson.words.size)
            assertEquals(List(10) { "choice" } + listOf("match", "match", "typing", "typing", "order"), lesson.questions.map { it.question.s("type") })
            lesson.sentences.zip(lesson.words).forEach { (line, word) ->
                assertEquals(word.obj("example").s("text"), line.s("text"))
                assertTrue(line.s("text"), line.a("tokens").any { lesson.isCore(it) && it.s("lexemeId") == word.s("lexemeId") })
            }
            assertEquals(lesson.coreIds, lesson.storyPages.flatten().flatMap { it.a("tokens") }.filter(lesson::isCore).map { it.s("lexemeId") }.toSet())
        }
        assertEquals(null, vocabLessonAsset("en-4000-book6-u1"))
        val spelling = catalog.spellingWords()
        assertEquals(600, spelling.size)
        assertEquals("4000 · Book 6 · Unit 01", spelling.first().songTitle)
        assertEquals("4000 · Book 6 · Unit 07", vocabLessonLabel(VocabBook.E4000B6, 7, 0, 0))
    }

    @Test fun bestScoreIsKept() {
        val scores = decodeEssentialScores("a=3/15;b=15/15;bad;c=1/0")
        assertEquals(mapOf("a" to (3 to 15), "b" to (15 to 15)), scores)
        val better = scores.withEssentialScore("a", 9, 15).withEssentialScore("b", 2, 15)
        assertEquals(9 to 15, better["a"])
        assertEquals(15 to 15, better["b"])
        assertEquals(better, decodeEssentialScores(encodeEssentialScores(better)))
    }

    @Test fun lessonIsCompleteFromEightyPercent() {
        assertEquals(12, lessonPassCount(15))
        assertEquals(LessonStatus.NEW, essentialLessonStatus(null))
        assertEquals(LessonStatus.PARTIAL, essentialLessonStatus(11 to 15))
        assertEquals(LessonStatus.DONE, essentialLessonStatus(12 to 15))
        assertEquals(LessonStatus.DONE, essentialLessonStatus(15 to 15))
        assertEquals(LessonStatus.PARTIAL, essentialLessonStatus(0 to 15))
    }
}
