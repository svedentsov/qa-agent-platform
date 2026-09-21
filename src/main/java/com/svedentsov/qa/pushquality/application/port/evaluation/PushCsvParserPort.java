package com.svedentsov.qa.pushquality.application.port.evaluation;

import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.CsvRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.CsvTokenRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ColumnMapping;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Preflight;
import org.reactivestreams.Publisher;
import org.springframework.core.io.buffer.DataBuffer;
import reactor.core.publisher.Flux;

import java.io.InputStream;
import java.util.function.Consumer;

/**
 * Parses and streams the untrusted CSV input under bounded demand.
 */
public interface PushCsvParserPort {

    Preflight preflight(InputStream input);

    /**
     * Rebuilds every accepted source row for the interactive draft view.
     * The parser-level row limit still bounds the result.
     */
    Preflight draftPreview(InputStream input);

    long parse(
        InputStream input,
        ColumnMapping mapping,
        Consumer<CsvRow> consumer
    );

    Flux<CsvRow> rows(
        Publisher<DataBuffer> input,
        ColumnMapping mapping
    );

    /**
     * Streams strict CSV tokens without applying the retired candidate mapping.
     *
     * <p>The versioned dataset importer owns its explicit v1 header contract
     * after this parser has enforced encoding, structure and byte limits.</p>
     */
    Flux<CsvTokenRow> tokenRows(Publisher<DataBuffer> input);

}
