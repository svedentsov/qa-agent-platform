package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluatorInputResolver.SourceState;
import com.svedentsov.qa.pushquality.application.PushEvaluatorMappingSourceReader.PreparedItem;
import com.svedentsov.qa.pushquality.application.PushEvaluatorMappingSourceReader.State;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushCsvParserPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetInputCsvWriter;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetInputProjectionPort.InputSnapshot;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.PushInput;
import com.svedentsov.qa.pushquality.domain.PushCandidateInputContract;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushCsvContractException;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ColumnMapping;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.CsvRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputSource;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.util.*;

/** Shared pure CSV/provenance preparation after an authorized or durable input-only read. */
@Component
public final class PushEvaluatorInputMaterializer {
    private final PushCsvParserPort parser;
    private final ObjectMapper mapper;

    public PushEvaluatorInputMaterializer(PushCsvParserPort parser,ObjectMapper mapper) {
        this.parser=Objects.requireNonNull(parser); this.mapper=Objects.requireNonNull(mapper);
    }

    public MaterializedInput prepare(InputSnapshot snapshot) {
        Objects.requireNonNull(snapshot);
        Map<InputSource,SourceState> provenance=sourceStates(SourceState.UNKNOWN);
        byte[] csv=null;
        try {
            if (snapshot.inputJson()==null || snapshot.inputJson().length()>262144) {
                return rejected(snapshot,State.UNAVAILABLE,"SOURCE_PAYLOAD_UNAVAILABLE",provenance);
            }
            JsonNode source=mapper.readTree(snapshot.inputJson());
            if (source==null || !source.isObject()) return rejected(snapshot,State.INVALID_SOURCE,"SOURCE_INPUT_INVALID",provenance);
            provenance=provenance(source);
            var input=new PushInput(text(source,"title"),text(source,"body"),null,null,null,text(source,"id"),
                text(source,"insightTitle"),text(source,"insightDescription"),text(source,"subjectGroupKey"));
            csv=PushDatasetInputCsvWriter.write(List.of(input));
            List<CsvRow> rows=new ArrayList<>(); parser.parse(
                new ByteArrayInputStream(csv), ColumnMapping.canonical(), rows::add
            );
            if (rows.size()!=1) throw new IllegalStateException("Unexpected source row count");
            var row=rows.getFirst();
            // CSV parsing validates the source; its canonical form must not replace
            // the frozen input used by both preview and diagnostic execution.
            var normalized=new NormalizedContent(input.title(),input.body(),input.insightTitle(),input.insightDescription());
            var content=new SemanticContentItem(snapshot.itemId().toString(),PushContentFingerprints.normalizedContentHash(normalized),
                normalized.title(),normalized.description(),List.of(),List.of(),text(source,"campaignContext"),
                normalized.hasInsight()?normalized.insightTitle():null,normalized.hasInsight()?normalized.insightDescription():null);
            var preview=new PreparedItem(snapshot.itemId(),snapshot.ordinal(),snapshot.itemRevision(),State.READY,null,provenance,content,
                PushCandidateInputContract.duplicateCandidateKey(row.id(),row.insightTitle(),row.insightDescription(),row.pushTitle(),row.pushText()));
            return new MaterializedInput(preview,normalized,row.id());
        } catch (PushCsvContractException rejected) {
            return rejected(snapshot,State.INVALID_SOURCE,rejected.code(),provenance);
        } catch (java.io.IOException | IllegalArgumentException | IllegalStateException invalid) {
            return rejected(snapshot,State.INVALID_SOURCE,"SOURCE_INPUT_INVALID",provenance);
        } finally { if (csv!=null) Arrays.fill(csv,(byte)0); }
    }

    public record MaterializedInput(PreparedItem preview,@JsonIgnore NormalizedContent normalized,@JsonIgnore String recipientId) {
        public MaterializedInput {
            Objects.requireNonNull(preview);
            if (preview.state()==State.READY ? normalized==null : normalized!=null || recipientId!=null) {
                throw new IllegalArgumentException("Materialized input state is inconsistent");
            }
        }
        @Override public String toString() { return "MaterializedInput[itemId="+preview.itemId()+", state="+preview.state()+", source=[REDACTED]]"; }
    }
    private static MaterializedInput rejected(InputSnapshot snapshot,State state,String reason,Map<InputSource,SourceState> provenance) {
        return new MaterializedInput(new PreparedItem(snapshot.itemId(),snapshot.ordinal(),snapshot.itemRevision(),state,reason,provenance,null,null),null,null);
    }
    private static Map<InputSource,SourceState> provenance(JsonNode input) {
        var states=new EnumMap<InputSource,SourceState>(InputSource.class);
        states.put(InputSource.TITLE,classify(input.get("title"))); states.put(InputSource.DESCRIPTION,classify(input.get("body")));
        states.put(InputSource.INSIGHT_TITLE,classify(input.get("insightTitle"))); states.put(InputSource.INSIGHT_DESCRIPTION,classify(input.get("insightDescription")));
        states.put(InputSource.CAMPAIGN_CONTEXT,classify(input.get("campaignContext"))); return Map.copyOf(states);
    }
    static Map<InputSource,SourceState> sourceStates(SourceState state) {
        var states=new EnumMap<InputSource,SourceState>(InputSource.class);
        for (var source:List.of(InputSource.TITLE,InputSource.DESCRIPTION,InputSource.INSIGHT_TITLE,InputSource.INSIGHT_DESCRIPTION)) states.put(source,state);
        states.put(InputSource.CAMPAIGN_CONTEXT,SourceState.UNAVAILABLE); return Map.copyOf(states);
    }
    private static SourceState classify(JsonNode value) {
        return value==null?SourceState.MISSING:value.isNull()?SourceState.NULL:!value.isTextual()?SourceState.UNKNOWN:value.textValue().isBlank()?SourceState.EMPTY:SourceState.VALUE;
    }
    private static String text(JsonNode source,String key) {
        var value=source.get(key); if (value==null || value.isNull()) return null;
        if (!value.isTextual()) throw new IllegalArgumentException("Input field is not text"); return value.textValue();
    }
}
