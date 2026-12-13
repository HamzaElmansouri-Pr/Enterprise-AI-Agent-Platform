package com.elmacore.agentplatform.tool.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/** Decimal operands, four operations, six fractional output digits; no expression language. */
public record Arithmetic(Operation operation,String left,String right) {
    public enum Operation {ADD,SUBTRACT,MULTIPLY,DIVIDE}
    private static final BigDecimal MAX_RESULT=new BigDecimal("1000000000000");
    public Arithmetic {
        Objects.requireNonNull(operation);
        for(String value:new String[]{left,right})
            if(value==null || !value.matches("-?[0-9]{1,9}(\\.[0-9]{1,6})?"))
                throw new IllegalArgumentException("Invalid bounded decimal operand");
    }
    public String value() {
        var a=new BigDecimal(left);var b=new BigDecimal(right);
        if(operation==Operation.DIVIDE && b.signum()==0) throw new ToolFailure("division_by_zero",422);
        var result=switch(operation) {
            case ADD -> a.add(b);
            case SUBTRACT -> a.subtract(b);
            case MULTIPLY -> a.multiply(b);
            case DIVIDE -> a.divide(b,6,RoundingMode.HALF_EVEN);
        };
        if(result.abs().compareTo(MAX_RESULT)>0) throw new ToolFailure("arithmetic_overflow",422);
        return result.setScale(6,RoundingMode.HALF_EVEN).stripTrailingZeros().toPlainString();
    }
    @Override public String toString() {return "Arithmetic[redacted]";}
}
