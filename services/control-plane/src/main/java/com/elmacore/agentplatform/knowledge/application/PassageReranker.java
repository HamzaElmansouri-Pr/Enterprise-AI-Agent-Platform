package com.elmacore.agentplatform.knowledge.application;

import java.util.List;

/** Local bounded reranking only; implementations must preserve original passage identity. */
public interface PassageReranker {
    List<KnowledgeStore.Match> rerank(String query, List<KnowledgeStore.Match> candidates);
}
