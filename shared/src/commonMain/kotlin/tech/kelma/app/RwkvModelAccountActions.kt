package tech.kelma.app

/**
 * Binds the Options "RWKV model" section to the signed-in account. The token
 * is read at call time so a sign-out or account switch takes effect at once.
 */
internal fun rwkvModelActions(
    syncService: KelmaSyncService,
    documents: CollectionDocumentIO,
    token: () -> String?,
    onSchedulerChanged: () -> Unit,
): RwkvModelActions {
    fun requireToken(): String = token() ?: throw KelmaSyncException("Sign in to use an RWKV model")
    return RwkvModelActions(
        loadStatus = { syncService.getRwkvStatus(requireToken()) },
        pickAndUpload = { licenseAcknowledged ->
            documents.openRwkvPackage()?.let { syncService.uploadRwkvModel(requireToken(), it, licenseAcknowledged) }
        },
        delete = { syncService.deleteRwkvModel(requireToken()).also { onSchedulerChanged() } },
        setRwkvScheduling = { useRwkv ->
            syncService.setRwkvScheduling(requireToken(), useRwkv)
            onSchedulerChanged() // pull the new profile and the dates it publishes
        },
    )
}
