package com.elmacore.agentplatform.knowledge.application;

import java.util.*;

public final class RetrievalRanking {
    public static final int CANDIDATES_PER_MODE = 30;
    public static final int MAX_CANDIDATES = 60;
    private static final int RRF_CONSTANT = 60;
    private RetrievalRanking() {}
    public static List<KnowledgeStore.Match> fuse(List<KnowledgeStore.Match> dense, List<KnowledgeStore.Match> lexical) {
        var matches = new HashMap<UUID, KnowledgeStore.Match>();
        var scores = new HashMap<UUID, Double>();
        for (var list : List.of(dense, lexical)) {
            if (list.size() > CANDIDATES_PER_MODE) throw new IllegalArgumentException("Candidate bound exceeded");
            var seen = new HashSet<UUID>();
            for (int i = 0; i < list.size(); i++) {
                var match = list.get(i);
                if (seen.add(match.chunkId())) {
                    matches.putIfAbsent(match.chunkId(), match);
                    scores.merge(match.chunkId(), 1.0 / (RRF_CONSTANT + i + 1), Double::sum);
                }
            }
        }
        return matches.values().stream().map(m -> new KnowledgeStore.Match(m.documentId(), m.filename(),
            m.chunkId(), m.text(), scores.get(m.chunkId()), m.sourcePage()))
            .sorted(Comparator.comparingDouble(KnowledgeStore.Match::score).reversed()
                .thenComparing(m -> m.documentId().toString()).thenComparing(m -> m.chunkId().toString())).toList();
    }
}
