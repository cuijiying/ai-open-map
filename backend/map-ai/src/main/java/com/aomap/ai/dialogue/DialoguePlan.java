package com.aomap.ai.dialogue;

import java.util.List;

public record DialoguePlan(String reply, List<MapAction> actions, List<FollowUp> followUps, List<String> choices) {

    public DialoguePlan(String reply, List<MapAction> actions, List<FollowUp> followUps) {
        this(reply, actions, followUps, List.of());
    }

    public static DialoguePlan ask(String question, List<String> choices) {
        return new DialoguePlan(question, List.of(), List.of(), choices);
    }
}
