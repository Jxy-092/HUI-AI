"use strict";

export function readLegacyConversations() {
    const prefix = "java-agent.turn.v1.";
    const groups = new Map();
    try {
        for (let index = 0; index < localStorage.length; index++) {
            const key = localStorage.key(index);
            if (!key || !key.startsWith(prefix)) continue;
            try {
                const turn = JSON.parse(localStorage.getItem(key));
                if (!turn || (turn.type !== "java" && turn.type !== "general") || typeof turn.question !== "string"
                        || typeof turn.id !== "string" || typeof turn.conversationId !== "string" || !Number.isFinite(turn.time)) continue;
                let group = groups.get(turn.conversationId);
                if (!group) {
                    group = {legacyId: turn.conversationId, assistantType: turn.type, turns: []};
                    groups.set(group.legacyId, group);
                }
                if (turn.type === group.assistantType) {
                    group.turns.push({id: turn.id, question: turn.question, time: turn.time, reply: turn.reply || null});
                }
            } catch {
                // Skip one malformed legacy record.
            }
        }
    } catch {
        // Browsers can disable local storage.
    }
    return [...groups.values()].map(group => {
        group.turns.sort((a, b) => a.time - b.time || a.id.localeCompare(b.id));
        return {...group, title: group.turns[0].question};
    });
}
