package com.guardianai.app.data

fun unnotifiedActiveSosIds(
    events: Iterable<SosEventDto>,
    alreadyNotifiedIds: Set<Int>,
): List<Int> = events.asSequence()
    .filterNot { it.resolved }
    .map { it.id }
    .filterNot { it in alreadyNotifiedIds }
    .distinct()
    .toList()
