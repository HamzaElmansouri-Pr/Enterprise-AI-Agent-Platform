package com.elmacore.agentplatform.tool.domain;

import java.util.regex.Pattern;

/** Deliberately narrow synthetic document format. Other text cannot select tools or grant approval. */
public final class RegistrationEstimate {
    private RegistrationEstimate() {}
    public static Calculation parse(String text) {
        return new Calculation(field(text,"Registration fee (MAD)","[0-9]{1,9}(\\.[0-9]{1,2})?"),
            Integer.parseInt(field(text,"Applicant count","[0-9]{1,3}")));
    }
    private static String field(String text,String label,String numeric) {
        var match=Pattern.compile("(?m)^"+Pattern.quote(label)+": ("+numeric+")\\r?$").matcher(text);
        if(!match.find()) throw new ToolFailure("demo_document_values_required",422);
        String value=match.group(1);
        if(match.find()) throw new ToolFailure("demo_document_values_ambiguous",422);
        return value;
    }
}
