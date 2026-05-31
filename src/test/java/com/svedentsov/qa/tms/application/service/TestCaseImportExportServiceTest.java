package com.svedentsov.qa.tms.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.tms.domain.testcase.model.Priority;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseStatus;
import com.svedentsov.qa.tms.domain.testcase.model.TestType;
import com.svedentsov.qa.tms.application.service.TestCaseImportExportService.TestCaseImportDto;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import com.svedentsov.qa.tms.application.mapper.TestCaseMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@ExtendWith(MockitoExtension.class)
class TestCaseImportExportServiceTest {

    @Mock
    private TestCaseRepository testCaseRepository;

    @Mock
    private TestCaseMapper mapper;

    private TestCaseImportExportService service;
    private Method parseCsvMethod;

    @BeforeEach
    void setUp() throws NoSuchMethodException {
        service = new TestCaseImportExportService(testCaseRepository, mapper, new ObjectMapper());
        parseCsvMethod = TestCaseImportExportService.class.getDeclaredMethod("parseCsv", String.class);
        parseCsvMethod.setAccessible(true);
    }

    @Test
    void shouldFailOnCsvRowsWithMissingColumns() throws Exception {
        String malformed = "id,title,description,type,priority,status\n1,Smoke,desc,POSITIVE,MEDIUM,DRAFT";

        InvocationTargetException error = assertThrows(
                InvocationTargetException.class,
                () -> parseCsvMethod.invoke(service, malformed)
        );

        assertEquals("Invalid CSV row 2: expected at least 11 columns, got 6", error.getCause().getMessage());
    }

    @Test
    void shouldFailOnCsvRowsWithInvalidType() throws Exception {
        String malformed = "id,title,description,type,priority,status,preconditions,steps,expected,tags,automated,unused\n"
                + "1,Smoke,desc,UNKNOWN,MEDIUM,DRAFT,No preconditions,[{\"text\":\"step\"}],Expected,\"tag1; tag2\",true";

        InvocationTargetException error = assertThrows(
                InvocationTargetException.class,
                () -> parseCsvMethod.invoke(service, malformed)
        );

        assertEquals("Invalid CSV row 2: Invalid test case type value: UNKNOWN", error.getCause().getMessage());
    }

    @Test
    void shouldFailOnCsvRowsWithInvalidAutomatedValue() throws Exception {
        String malformed = "id,title,description,type,priority,status,preconditions,steps,expected,tags,automated,unused\n"
                + "1,Smoke,desc,POSITIVE,MEDIUM,DRAFT,No preconditions,[{\"text\":\"step\"}],Expected,\"tag1; tag2\",notbool";

        InvocationTargetException error = assertThrows(
                InvocationTargetException.class,
                () -> parseCsvMethod.invoke(service, malformed)
        );

        assertEquals("Invalid CSV row 2: Invalid automated flag value: notbool", error.getCause().getMessage());
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldParseLegacyCsvRow() throws Exception {
        String valid = "id,title,description,type,priority,status,preconditions,steps,expected,tags,automated,unused\n"
                + "1,Smoke,desc,POSITIVE,MEDIUM,DRAFT,No preconditions,[{\"text\":\"step\"}],Expected,\"tag1; tag2\",true";

        List<TestCaseImportDto> parsed = (List<TestCaseImportDto>) parseCsvMethod.invoke(service, valid);

        assertEquals(1, parsed.size());
        TestCaseImportDto dto = parsed.get(0);
        assertEquals("Smoke", dto.getTitle());
        assertEquals("desc", dto.getDescription());
        assertEquals(TestType.POSITIVE, dto.getType());
        assertEquals(Priority.MEDIUM, dto.getPriority());
        assertEquals(TestCaseStatus.DRAFT, dto.getStatus());
        assertEquals("Expected", dto.getExpectedResult());
        assertEquals(true, dto.isAutomated());
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldParseExportedCsvRowWithCreatedByAndCreatedAt() throws Exception {
        String valid = "ID,Title,Description,Type,Priority,Status,Preconditions,Steps,ExpectedResult,Automated,CreatedBy,CreatedAt\n"
                + "1,Smoke,desc,POSITIVE,MEDIUM,DRAFT,No preconditions,[{\"text\":\"step\"}],Expected,true,qa-user,2026-05-30T12:00:00Z";

        List<TestCaseImportDto> parsed = (List<TestCaseImportDto>) parseCsvMethod.invoke(service, valid);

        assertEquals(1, parsed.size());
        TestCaseImportDto dto = parsed.get(0);
        assertEquals(true, dto.isAutomated());
        assertEquals(List.of(), dto.getTags());
    }
}
