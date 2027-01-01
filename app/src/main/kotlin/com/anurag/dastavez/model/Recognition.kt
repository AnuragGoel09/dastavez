package com.anurag.dastavez.model

import com.anurag.dastavez.core.classify.ClassificationInput
import com.anurag.dastavez.core.meaning.AiSorter
import com.anurag.dastavez.core.meaning.MeaningClassifier
import com.anurag.dastavez.core.meaning.SecondOpinion
import com.anurag.dastavez.data.AiSettings

/**
 * The one place that decides who gives the second opinion: the user's AI service when it is set up, else the model
 * on this phone, else nobody. To add another way, add it here.
 */
class Recognition(private val settings: AiSettings, private val phone: MeaningModel, ownerName: () -> String) : SecondOpinion {
    private val onPhone = MeaningClassifier(phone)
    private val service = AiSorter(settings::activeProvider, ownerName)

    val usesService: Boolean get() = settings.sortsPapers && settings.activeProvider() != null
    val inUse: Boolean get() = usesService || phone.isUsable

    /** False while the service is not asked because of a problem. */
    val canAskService: Boolean get() = usesService && !service.isPaused
    val problem: String? get() = service.problem.takeIf { usesService }

    /** Who decides now, and in which way. When this changes, waiting papers are sorted again. */
    val id: String get() = if (usesService) "ai2/${settings.providerId}/${settings.config(settings.providerId).model}" else "${phone.isUsable}"

    /** How many papers are worth collecting before asking. The model on the phone gains nothing from waiting. */
    val groupSize: Int get() = if (usesService) AiSorter.PAPERS_PER_REQUEST * AiSorter.REQUESTS_AT_ONCE else 1

    override suspend fun rank(papers: List<ClassificationInput>) = (if (usesService) service else onPhone).rank(papers)

    fun tryAgain() = service.resume()
}
