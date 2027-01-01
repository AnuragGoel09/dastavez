package com.anurag.dastavez

import android.app.Application
import android.content.Context
import androidx.room.Room
import com.anurag.dastavez.core.agent.PaperAgent
import com.anurag.dastavez.core.ai.AiProviderRegistry
import com.anurag.dastavez.core.ai.UrlConnectionHttpClient
import com.anurag.dastavez.core.classify.AiClassifier
import com.anurag.dastavez.core.classify.ClassifierChain
import com.anurag.dastavez.core.classify.RuleBasedClassifier
import com.anurag.dastavez.core.meaning.Judge
import com.anurag.dastavez.core.search.LocalSearch
import com.anurag.dastavez.data.AiSettings
import com.anurag.dastavez.data.AppSettings
import com.anurag.dastavez.data.DastavezDatabase
import com.anurag.dastavez.data.DocumentRepository
import com.anurag.dastavez.data.FileStore
import com.anurag.dastavez.data.PageReader
import com.anurag.dastavez.diagnostics.CrashGuard
import com.anurag.dastavez.model.MeaningModel
import com.anurag.dastavez.model.ModelStore
import com.anurag.dastavez.model.Recognition
import com.anurag.dastavez.scan.Notifications
import com.anurag.dastavez.scan.PhoneScanner
import com.anurag.dastavez.scan.ScanScheduler

class DastavezApp : Application() {
    val guard by lazy { CrashGuard(this) }
    val container by lazy { AppContainer(this, guard) }

    override fun onCreate() {
        super.onCreate()
        // The guard comes first, so that it can also record problems during the start.
        if (!guard.needsRescue) startNormally()
    }

    fun startNormally() {
        Notifications.createChannels(this)
        ScanScheduler.startRegularCheck(this)
        if (container.settings.watchFiles) ScanScheduler.watch(this)
    }
}

/** Manual dependency injection: every object is created and connected here. */
class AppContainer(val context: Context, val guard: CrashGuard) {
    val providers = AiProviderRegistry(UrlConnectionHttpClient())
    val aiSettings = AiSettings(context, providers)
    val settings = AppSettings(context)
    val files = FileStore(context)
    val pages = PageReader()
    val modelStore = ModelStore(context)
    val meaningModel = MeaningModel(context, modelStore, guard)
    val recognition = Recognition(aiSettings, meaningModel) { settings.profile.name }
    val localSearch = LocalSearch()
    val agent = PaperAgent(aiSettings::activeProvider, { settings.profile.name })

    val database: DastavezDatabase = Room.databaseBuilder(context, DastavezDatabase::class.java, AppSettings.DATABASE)
        .addMigrations(DastavezDatabase.MIGRATION_1_2, DastavezDatabase.MIGRATION_2_3)
        .build()

    private val aiClassifier = AiClassifier(aiSettings::activeProvider)

    val repository = DocumentRepository(
        context = context,
        dao = database.documents(),
        found = database.foundFiles(),
        files = files,
        pages = pages,
        judge = Judge(RuleBasedClassifier(), recognition),
        aiOnly = ClassifierChain(listOf(aiClassifier)),
        settings = settings,
        recognition = recognition,
    )

    val scanner = PhoneScanner(database.documents(), database.foundFiles(), files, pages, settings, repository, recognition, meaningModel, guard)
}
