package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushUploadSource;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushUploadNormalizerPort;
import com.svedentsov.qa.pushquality.domain.PushCsvContractException;
import com.svedentsov.qa.shared.exception.PayloadTooLargeException;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.Locale;

/**
 * Keeps CSV uploads streaming and converts bounded XLSX uploads to the same
 * canonical CSV representation before PostgreSQL storage and preflight.
 */
@Component
public final class XlsxAwarePushUploadNormalizer
    implements PushUploadNormalizerPort {

    private final PushXlsxToCsvConverter converter =
        new PushXlsxToCsvConverter();

    @Override
    public Mono<PushUploadSource> normalize(PushUploadSource source) {
        if (source == null || source.filename() == null) {
            return Mono.error(new IllegalArgumentException(
                "Push Quality upload source is required"
            ));
        }
        String filename = source.filename().toLowerCase(Locale.ROOT);
        if (filename.endsWith(".csv")) {
            return Mono.just(source);
        }
        if (!filename.endsWith(".xlsx")) {
            return Mono.error(new PushCsvContractException(
                "CSV_FILE_REQUIRED",
                "CSV or XLSX file is required"
            ));
        }
        return DataBufferUtils.join(
                Flux.from(source.content()),
                Math.toIntExact(PushQualityStorageProperties.MAX_UPLOAD_BYTES)
            )
            .switchIfEmpty(Mono.error(new PushCsvContractException(
                "XLSX_EMPTY",
                "XLSX file must not be empty"
            )))
            .map(XlsxAwarePushUploadNormalizer::bytesAndRelease)
            .flatMap(bytes -> Mono.fromCallable(() -> converter.convert(bytes))
                .subscribeOn(Schedulers.boundedElastic()))
            .map(bytes -> new PushUploadSource(
                source.filename(),
                Mono.just(DefaultDataBufferFactory.sharedInstance.wrap(bytes))
            ))
            .onErrorMap(
                DataBufferLimitException.class,
                ignored -> new PayloadTooLargeException(
                    PushQualityStorageProperties.MAX_UPLOAD_BYTES
                )
            );
    }

    private static byte[] bytesAndRelease(DataBuffer buffer) {
        try {
            byte[] result = new byte[buffer.readableByteCount()];
            buffer.read(result);
            return result;
        } finally {
            DataBufferUtils.release(buffer);
        }
    }
}
