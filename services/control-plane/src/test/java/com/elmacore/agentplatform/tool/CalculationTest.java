package com.elmacore.agentplatform.tool;

import com.elmacore.agentplatform.tool.domain.Calculation;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class CalculationTest {
    @Test void multipliesDecimalsExactlyWithBoundedOutput() {
        assertThat(new Calculation("250",3).total()).isEqualTo("750");
        assertThat(new Calculation("0.10",3).total()).isEqualTo("0.3");
        assertThat(new Calculation("999999999.99",100).total()).isEqualTo("99999999999");
    }
    @Test void rejectsExpressionsNonfiniteAndOversizedInputs() {
        for(String input:new String[]{null,"", "1+2", "NaN", "Infinity", "1e99", "-1", "1.001", "1000000000", "__import__('os')"})
            assertThatThrownBy(()->new Calculation(input,3)).isInstanceOf(IllegalArgumentException.class);
        for(int count:new int[]{-1,0,101,Integer.MAX_VALUE})
            assertThatThrownBy(()->new Calculation("250",count)).isInstanceOf(IllegalArgumentException.class);
    }
}
