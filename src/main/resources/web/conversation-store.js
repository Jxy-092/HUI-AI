"use strict";

const conversationStore = (() => {
    const prefix = "java-agent.turn.v1.";
    const conversations = new Map();

    function readTurn(value) {
        try {
            const turn = JSON.parse(value);
            if (turn && typeof turn.id === "string" && typeof turn.conversationId === "string"
                    && (turn.type === "java" || turn.type === "general")
                    && Number.isFinite(turn.time) && typeof turn.question === "string"
                    && (turn.reply === null || typeof turn.reply?.content === "string")) {
                return turn;
            }
        } catch {
            // An invalid record does not affect other conversations.
        }
        return null;
    }

    function remember(turn) {
        let conversation = conversations.get(turn.conversationId);
        if (!conversation) {
            conversation = {id: turn.conversationId, type: turn.type, turns: new Map()};
            conversations.set(turn.conversationId, conversation);
        }
        if (conversation.type === turn.type) conversation.turns.set(turn.id, turn);
    }

    function get(id) {
        const conversation = conversations.get(id);
        if (!conversation) return null;
        const turns = [...conversation.turns.values()].sort((a, b) => a.time - b.time || a.id.localeCompare(b.id));
        return {id, type: conversation.type, turns};
    }

    try {
        for (let index = 0; index < localStorage.length; index++) {
            const key = localStorage.key(index);
            if (!key || !key.startsWith(prefix)) continue;
            const turn = readTurn(localStorage.getItem(key));
            if (turn) remember(turn);
        }
    } catch {
        // The current page still works when browser storage is blocked.
    }

    return {
        get,
        list() {
            return [...conversations.keys()].map(get)
                .sort((a, b) => b.turns.at(-1).time - a.turns.at(-1).time);
        },
        save(turn) {
            remember(turn);
            try {
                localStorage.setItem(prefix + turn.id, JSON.stringify(turn));
                return true;
            } catch {
                return false;
            }
        },
        onChange(listener) {
            window.addEventListener("storage", event => {
                if (!event.key || !event.key.startsWith(prefix) || !event.newValue) return;
                const turn = readTurn(event.newValue);
                if (!turn) return;
                remember(turn);
                listener(turn.conversationId);
            });
        }
    };
})();
