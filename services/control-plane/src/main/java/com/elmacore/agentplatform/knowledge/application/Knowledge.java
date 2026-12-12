package com.elmacore.agentplatform.knowledge.application;

import com.elmacore.agentplatform.identity.application.*;
import com.elmacore.agentplatform.identity.domain.Role;
import com.elmacore.agentplatform.knowledge.domain.*;
import com.elmacore.agentplatform.tenancy.application.TenantTransactions;
import java.util.List;
import java.util.UUID;

public final class Knowledge {
    private final MembershipAuthorization authorization;
    private final TenantTransactions transactions;
    private final KnowledgeStore store;
    private final Embeddings embeddings;
    private final RetrievalMode executionMode;
    public Knowledge(MembershipAuthorization authorization,TenantTransactions transactions,KnowledgeStore store,Embeddings embeddings,RetrievalMode executionMode) {
        this.authorization=authorization;this.transactions=transactions;this.store=store;this.embeddings=embeddings;this.executionMode=executionMode;
    }
    private AuthorizedTenant authorize(UUID user,UUID tenant,boolean write) {
        var scope=authorization.authorize(user,tenant);
        if(write && scope.role()==Role.MEMBER) throw new IdentityFailure(IdentityFailure.Reason.FORBIDDEN);
        return scope;
    }
    public KnowledgeDocument upload(UUID user,UUID tenant,Upload upload,UUID agent) {
        var scope=authorize(user,tenant,true);
        return transactions.execute(scope,()-> {
            if(agent!=null) store.draftAgent(tenant,agent);
            UUID id=UUID.randomUUID(); store.insert(tenant,id,upload);
            if(agent!=null) store.associate(tenant,id,agent);
            return store.get(tenant,id);
        });
    }
    public KnowledgeDocument get(UUID user,UUID tenant,UUID id) {
        var scope=authorize(user,tenant,false); return transactions.execute(scope,()->store.get(tenant,id));
    }
    public record Page(List<KnowledgeDocument> items,int page,int size,boolean hasNext) {
        @Override public String toString() { return "KnowledgePage[redacted]"; }
    }
    public Page list(UUID user,UUID tenant,int page,int size) {
        if(page<0 || size<1 || size>100 || (long)page*size>10000) throw new IllegalArgumentException("Invalid pagination");
        var scope=authorize(user,tenant,false);
        return transactions.execute(scope,()-> {
            var rows=store.list(tenant,size+1,(long)page*size);
            return new Page(List.copyOf(rows.subList(0,Math.min(size,rows.size()))),page,size,rows.size()>size);
        });
    }
    public KnowledgeDocument retry(UUID user,UUID tenant,UUID id) {
        var scope=authorize(user,tenant,true);
        return transactions.execute(scope,()-> {
            store.get(tenant,id).status().requireRetryable();
            if(!store.retry(tenant,id)) throw new KnowledgeFailure("document_not_failed",409);
            return store.get(tenant,id);
        });
    }
    public KnowledgeDocument associate(UUID user,UUID tenant,UUID document,UUID agent,boolean remove) {
        var scope=authorize(user,tenant,true);
        return transactions.execute(scope,()-> {
            var current=store.get(tenant,document);
            if(!remove && (current.agentIds().contains(agent) || store.associated(tenant,document,agent))) return current;
            if(remove) store.remove(tenant,document,agent);
            else { store.draftAgent(tenant,agent); store.associate(tenant,document,agent); }
            return store.get(tenant,document);
        });
    }
    private final java.util.concurrent.Semaphore searches = new java.util.concurrent.Semaphore(4);
    private final PassageReranker reranker = new QueryCoverageReranker();
    public record SearchResult(List<KnowledgeStore.Match> results, RetrievalMode mode, String rerankingStatus,
            int candidateCount, double latencyMs) {
        @Override public String toString() { return "KnowledgeSearchResult[redacted]"; }
    }
    public List<KnowledgeStore.Match> search(UUID user,UUID tenant,UUID agent,String query,Integer count) {
        return search(user,tenant,agent,query,count,executionMode,false).results();
    }
    public SearchResult search(UUID user,UUID tenant,UUID agent,String query,Integer count,RetrievalMode mode,boolean rerank) {
        long started=System.nanoTime();
        int topK=count==null?5:count;
        if(query==null || query.codePointCount(0,query.length())>1000 || query.indexOf(0)>=0 || query.codePoints().allMatch(c->Character.isWhitespace(c)||Character.isSpaceChar(c)) || topK<1 || topK>10 || mode==null || (rerank && mode!=RetrievalMode.HYBRID)) throw new IllegalArgumentException("Invalid search");
        if(!java.nio.charset.StandardCharsets.UTF_8.newEncoder().canEncode(query)) throw new IllegalArgumentException("Invalid query Unicode");
        var scope=authorize(user,tenant,false);
        if(!searches.tryAcquire()) throw new KnowledgeFailure("search_busy",503);
        try {
            transactions.execute(scope,()-> {store.draftAgent(tenant,agent);return null;});
            var vector=mode==RetrievalMode.LEXICAL?null:embeddings.embed("query",List.of(query)).getFirst();
            // No transaction during inference; current membership and lifecycle checked again before ranking.
            var current=authorize(user,tenant,false);
            var candidates=transactions.execute(current,()-> {
                store.draftAgent(tenant,agent);
                return switch(mode) {
                    case DENSE -> store.search(tenant,agent,vector,topK);
                    case LEXICAL -> store.lexical(tenant,agent,query,RetrievalRanking.CANDIDATES_PER_MODE);
                    case HYBRID -> RetrievalRanking.fuse(
                        store.search(tenant,agent,vector,RetrievalRanking.CANDIDATES_PER_MODE),
                        store.lexical(tenant,agent,query,RetrievalRanking.CANDIDATES_PER_MODE));
                };
            });
            int candidateCount=candidates.size();
            String status="DISABLED";
            if(rerank) {
                long before=System.nanoTime();
                var ranked=reranker.rerank(query,candidates);
                // Fixed local work (<=60 passages, each <=1200 code points); no threads, IO or downloads.
                if(System.nanoTime()-before<=50_000_000L) {candidates=ranked;status="DETERMINISTIC_COVERAGE";}
                else status="FALLBACK_TIMEOUT";
            }
            return new SearchResult(List.copyOf(candidates.subList(0,Math.min(topK,candidates.size()))),mode,status,
                candidateCount,(System.nanoTime()-started)/1_000_000.0);
        } finally {searches.release();}
    }
}
