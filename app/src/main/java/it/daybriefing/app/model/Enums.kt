package it.daybriefing.app.model

/** Valore salvato di un'enum: null se manca o non si riconosce (es. un nome di una versione futura). */
inline fun <reified E : Enum<E>> enumOrNull(name: String?): E? = enumValues<E>().firstOrNull { it.name == name }
