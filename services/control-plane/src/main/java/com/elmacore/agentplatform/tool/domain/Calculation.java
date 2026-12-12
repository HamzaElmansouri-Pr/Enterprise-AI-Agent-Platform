package com.elmacore.agentplatform.tool.domain;

import java.math.BigDecimal;

/** Deliberately small calculator: decimal multiplication, never executable expressions. */
public record Calculation(String unitFee, int applicants) {
    public Calculation {
        if(unitFee==null || !unitFee.matches("[0-9]{1,9}(\\.[0-9]{1,2})?") || applicants<1 || applicants>100)
            throw new IllegalArgumentException("Fee or applicant count outside demo limits");
    }
    public String total() {
        return new BigDecimal(unitFee).multiply(BigDecimal.valueOf(applicants)).stripTrailingZeros().toPlainString();
    }
}
