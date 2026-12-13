package com.elmacore.agentplatform.knowledge;

import com.elmacore.agentplatform.knowledge.application.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class RetrievalRankingTest {
    KnowledgeStore.Match match(int id,String text) {
        return new KnowledgeStore.Match(new UUID(0,id),"source.txt",new UUID(0,id),text,0.5,2);
    }
    @Test void fusionDeduplicatesAndUsesBothRanksWithStableTies() {
        var a=match(1,"passport");var b=match(2,"fee");var c=match(3,"calendar");
        var result=RetrievalRanking.fuse(List.of(a,b),List.of(c,b));
        assertThat(result).extracting(KnowledgeStore.Match::chunkId).containsExactly(b.chunkId(),a.chunkId(),c.chunkId());
        assertThat(result.getFirst().score()).isEqualTo(2.0/62);
        assertThat(RetrievalRanking.fuse(List.of(a,a),List.of())).hasSize(1);
        assertThat(RetrievalRanking.fuse(List.of(a,b),List.of(c,b))).isEqualTo(result);
        assertThatThrownBy(()->RetrievalRanking.fuse(Collections.nCopies(31,a),List.of())).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void coverageReranksMultilingualTextWithoutChangingIdentityAndKeepsTies() {
        var a=match(1,"calendar");var b=match(2,"جواز passport passeport");var c=match(3,"passport");
        var ranked=new QueryCoverageReranker().rerank("جواز passport",List.of(a,b,c));
        assertThat(ranked).containsExactly(b,c,a);
        assertThat(new QueryCoverageReranker().rerank("unknown",List.of(a,b))).containsExactly(a,b);
        assertThat(ranked.getFirst()).isSameAs(b);
        assertThatThrownBy(()->new QueryCoverageReranker().rerank("x",Collections.nCopies(61,a))).isInstanceOf(IllegalArgumentException.class);
    }
}
