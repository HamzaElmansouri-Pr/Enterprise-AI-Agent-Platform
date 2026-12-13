package com.elmacore.agentplatform.knowledge.application;

import java.util.*;
import java.util.regex.Pattern;

/** Deterministic unique query-token coverage baseline, explicitly not a neural model. */
public final class QueryCoverageReranker implements PassageReranker {
    private static final Pattern SEPARATOR = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static Set<String> tokens(String value) {
        return new HashSet<>(Arrays.asList(SEPARATOR.split(value.toLowerCase(Locale.ROOT))));
    }
    @Override public List<KnowledgeStore.Match> rerank(String query, List<KnowledgeStore.Match> candidates) {
        if (candidates.size() > RetrievalRanking.MAX_CANDIDATES || query.length() > 2000)
            throw new IllegalArgumentException("Reranking bounds exceeded");
        var terms = tokens(query); terms.remove("");
        var scores = new HashMap<UUID, Integer>();
        for (var candidate : candidates) {
            var found = tokens(candidate.text()); found.retainAll(terms);
            scores.put(candidate.chunkId(), found.size());
        }
        // Stable sort preserves fused rank for equal coverage; score remains the original RRF score.
        return candidates.stream().sorted(Comparator.comparingInt(
            (KnowledgeStore.Match match) -> scores.get(match.chunkId())).reversed()).toList();
    }
}
