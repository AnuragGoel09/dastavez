package com.anurag.dastavez

import android.app.Application
import android.content.Context
import androidx.room.Room
import com.anurag.dastavez.core.ai.AiProviderRegistry
import com.anurag.dastavez.core.ai.UrlConnectionHttpClient
import com.anurag.dastavez.core.classify.AiClassifier
import com.anurag.dastavez.core.classify.ClassifierChain
import com.anurag.dastavez.core.classify.RuleBasedClassifier
import com.anurag.dastavez.core.search.AiSearch
import com.anurag.dastavez.core.search.LocalSearch
import com.anurag.dastavez.data.AiSettings
import com.anurag.dastavez.data.DastavezDatabase
import com.anurag.dastavez.data.DocumentRepository
import com.anurag.dastavez.data.FileStore
import com.anurag.dastavez.data.PageReader

class DastavezApp : Application() {
    val container by lazy { AppContainer(this) }
}

/** Manual dependency injection: every object is created and connected here. */
class AppContainer(context: Context) {
    val providers = AiProviderRegistry(UrlConnectionHttpClient())
    val aiSettings = AiSettings(context, providers)
    val files = FileStore(context)
    val pages = PageReader()
    val localSearch = LocalSearch()
    val aiSearch = AiSearch(aiSettings::activeProvider)

    private val database = Room.databaseBuilder(context, DastavezDatabase::class.java, "dastavez.db").build()

    val repository = DocumentRepository(
        dao = database.documents(),
        files = files,
        pages = pages,
        classifier = ClassifierChain(listOf(RuleBasedClassifier(), AiClassifier(aiSettings::activeProvider))),
    )
}
