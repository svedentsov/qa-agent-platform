package com.svedentsov.qa.pushquality.application.port.evaluation;

import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.CsvRow;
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

    default long parse(
        InputStream input,
        Consumer<CsvRow> consumer
    ) {
        return parse(input, null, consumer);
    }

    Flux<CsvRow> rows(
        Publisher<DataBuffer> input,
        ColumnMapping mapping
    );

    default Flux<CsvRow> rows(Publisher<DataBuffer> input) {
        return rows(input, null);
    }

}
