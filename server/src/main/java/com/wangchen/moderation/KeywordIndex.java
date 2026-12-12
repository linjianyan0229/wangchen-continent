package com.wangchen.moderation;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Aho-Corasick trie. Built privately, then published with the enclosing rules snapshot. */
final class KeywordIndex {
    private static final class Node {
        final Map<Character, Node> edges = new HashMap<>();
        final List<String> allowed = new ArrayList<>();
        final List<ModerationRules.Match> hits = new ArrayList<>();
        Node failure;
    }

    private final Node root = new Node();

    KeywordIndex(Map<ModerationCategory, List<String>> words, List<String> whitelist) {
        words.forEach((category, entries) -> entries.forEach(word ->
                insert(word).hits.add(new ModerationRules.Match(category, word))));
        whitelist.forEach(word -> insert(word).allowed.add(word));
        var queue = new ArrayDeque<>(root.edges.values());
        for (Node node : queue) node.failure = root;
        while (!queue.isEmpty()) {
            Node parent = queue.removeFirst();
            parent.edges.forEach((ch, child) -> {
                child.failure = advance(parent.failure, ch);
                child.hits.addAll(child.failure.hits);
                child.allowed.addAll(child.failure.allowed);
                queue.addLast(child);
            });
        }
    }

    private Node insert(String word) {
        Node state = root;
        for (int i = 0; i < word.length(); i++) {
            state = state.edges.computeIfAbsent(word.charAt(i), unused -> new Node());
        }
        return state;
    }

    private Node advance(Node state, char ch) {
        while (state != root && !state.edges.containsKey(ch)) state = state.failure;
        return state.edges.getOrDefault(ch, root);
    }

    // Only exempt a violence hit fully contained in one game term. Never skip the rest
    // of the message or join text across a removed whitelist span.
    ModerationRules.Match find(String text) {
        Node state = root;
        int[] allowedEnd = null;
        List<LocatedHit> violence = null;
        for (int i = 0; i < text.length(); i++) {
            state = advance(state, text.charAt(i));
            if (!state.allowed.isEmpty()) {
                if (allowedEnd == null) allowedEnd = new int[text.length()];
                for (String word : state.allowed) allowedEnd[i + 1 - word.length()] = i + 1;
            }
            if (state.hits.isEmpty()) continue;
            for (var hit : state.hits) {
                if (hit.category() != ModerationCategory.VIOLENCE) return hit;
                if (violence == null) violence = new ArrayList<>();
                violence.add(new LocatedHit(i + 1, hit));
            }
        }
        if (violence == null) return null;
        if (allowedEnd == null) return violence.getFirst().match();
        for (int i = 1; i < allowedEnd.length; i++) {
            allowedEnd[i] = Math.max(allowedEnd[i - 1], allowedEnd[i]);
        }
        for (LocatedHit hit : violence) {
            if (allowedEnd[hit.end() - hit.match().rule().length()] < hit.end()) return hit.match();
        }
        return null;
    }

    private record LocatedHit(int end, ModerationRules.Match match) { }
}
