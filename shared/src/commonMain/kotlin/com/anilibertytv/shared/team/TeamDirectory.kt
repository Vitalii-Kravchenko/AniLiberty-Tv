package com.anilibertytv.shared.team

import com.anilibertytv.shared.model.MemberDto
import com.anilibertytv.shared.model.TeamDto
import com.anilibertytv.shared.model.TeamRoleDto
import com.anilibertytv.shared.model.TeamUserDto

/**
 * Команда AniLiberty (§4.14): лиги, роли и участники. Участник релиза (`/members`) связан с
 * участником команды только ником — других общих полей API не даёт.
 */
class TeamDirectory(
    teams: List<TeamDto>,
    roles: List<TeamRoleDto>,
    users: List<TeamUserDto>,
) {
    /** Лиги по порядку сайта; пустые не показываем. */
    val teams: List<TeamDto> = teams.sortedBy { it.sortOrder }.filter { t -> users.any { it.team?.id == t.id } }

    /** Роли, у которых есть хотя бы один участник. */
    val roles: List<TeamRoleDto> = roles.sortedBy { it.sortOrder }.filter { r -> users.any { u -> u.roles.any { it.id == r.id } } }

    val users: List<TeamUserDto> = users.sortedWith(compareBy({ it.sortOrder }, { it.nickname.lowercase() }))

    private val byNick = this.users.associateBy { it.nickname.trim().lowercase() }

    /** Участники лиги [teamId] (null — все), только с ролью [roleId] (null — любая). */
    fun filter(teamId: String?, roleId: String?): List<TeamUserDto> = users.filter { u ->
        (teamId == null || u.team?.id == teamId) && (roleId == null || u.roles.any { it.id == roleId })
    }

    /** Сколько участников в лиге (вкладки со счётчиками) с учётом выбранной роли. */
    fun count(teamId: String?, roleId: String?): Int = filter(teamId, roleId).size

    /** Карточка участника релиза: тот же человек в команде, если ник совпал. */
    fun find(nickname: String): TeamUserDto? = byNick[nickname.trim().lowercase()]

    companion object {
        /** Инициал вместо аватара: первая буква или цифра ника. */
        fun initial(nickname: String): String =
            nickname.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"

        /**
         * Команда релиза по ролям в порядке сайта: роли и ники без повторов. Неизвестные роли — в конце,
         * в порядке появления.
         */
        fun groupMembers(members: List<MemberDto>): List<Pair<String, List<MemberDto>>> {
            val groups = LinkedHashMap<String, MutableList<MemberDto>>()
            val labels = mutableMapOf<String, String>()
            members.forEach { m ->
                val key = m.role?.value ?: m.role?.description ?: return@forEach
                labels.getOrPut(key) { m.role?.description ?: key }
                val list = groups.getOrPut(key) { mutableListOf() }
                if (list.none { it.nickname.equals(m.nickname, ignoreCase = true) }) list += m
            }
            return groups.entries
                .sortedBy { (k, _) -> ROLE_ORDER.indexOf(k).let { if (it < 0) Int.MAX_VALUE else it } }
                .map { (k, v) -> labels.getValue(k) to v.toList() }
        }

        private val ROLE_ORDER = listOf("voicing", "timing", "translating", "editing", "decorating", "hevc")
    }
}
