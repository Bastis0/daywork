package de.daywork.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class Place { OFFICE, HOME }

@Serializable
enum class AbsenceKind { VACATION, SICK, CHILD_SICK, OVERTIME_COMP }

/** German federal state, for public holidays. */
@Serializable
enum class State { BW, BY, BE, BB, HB, HH, HE, MV, NI, NW, RP, SL, SN, ST, SH, TH }
