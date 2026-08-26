package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class PushCurrentHeadSuccessorProfilePublicationScriptContractTest {

    private static final Path SCRIPT = Path.of(
        "scripts/push-quality/Publish-CurrentHeadSuccessorProfile.ps1"
    );

    @Test
    void pinsTheExactV31SourceAndCurrentHeadReplacementCardinality()
        throws Exception {
        String script = Files.readString(SCRIPT);

        assertThat(script)
            .contains("$SourceProfileId = "
                + "'ced57225-9852-4078-8bbd-56666e6b0e30'")
            .contains("$SourceVersion = 31")
            .contains("$ExpectedTargetVersion = 32")
            .contains("$ExpectedBindingCount = 95")
            .contains("$ExpectedFormulaWeightCount = 93")
            .contains("$ExpectedChangedBindingCount = 92")
            .contains("$ExpectedChangedFormulaWeightCount = 90")
            .contains("$ExpectedChangedVersionFieldCount = 182")
            .contains("22e3a3c4d88ca02ab72d09cc0e069ca1013e99c19eeabc55377adc8caf79d784")
            .contains("98aede6da5bacb688daa0c85fb00c6477383bcd8840975a353c2fa3d192e5f36")
            .contains("'TOV_INSIGHT_UTILIZATION'")
            .contains("'TOV_PRODUCT_SCENARIO_FIT'")
            .contains("Formula replacements are not the exact scored subset")
            .contains("Source v31 digest mismatch")
            .contains("Source v31 API form fingerprint differs from the pinned ")
            .contains("$ExpectedSourceApiFormFingerprint")
            .contains("expectedSourceApiFormFingerprint = ")
            .contains("$ExpectedSourceApiFormFingerprint");
    }

    @Test
    void clonesTheWholeSourceAndChangesOnlyProductionHeadVersionIds()
        throws Exception {
        String script = Files.readString(SCRIPT);

        assertThat(script)
            .contains("$target = Clone-Json $SourceForm")
            .contains("foreach ($binding in @($target.evaluatorBindings))")
            .contains("foreach ($weight in @($target.scoreFormula.evaluatorWeights))")
            .contains("$binding.evaluatorVersionId = $targetId")
            .contains("$weight.evaluatorVersionId = $targetId")
            .contains("The target profile changes more than production-head version IDs")
            .contains("Target binding $code is not the current production head")
            .contains("Target formula owner $code is not the current production head")
            .contains("Production evaluator heads changed during profile publication")
            .contains("[string]::IsNullOrWhiteSpace($policyVersion)")
            .doesNotContain("description =")
            .doesNotContain("formula =");
    }

    @Test
    void isIdempotentOnlyForTheExactV32AndFailsClosedOnMismatchOrV33()
        throws Exception {
        String script = Files.readString(SCRIPT);

        assertThat(script)
            .contains("[int]$_.version -gt $ExpectedTargetVersion")
            .contains("Profile family contains forbidden v33+ successors")
            .contains("More than one profile occupies the v32 slot")
            .contains("The v32 slot exists but is not a published exact target")
            .contains("Published v32 exists but differs from the exact current-head target")
            .contains("Publication must create or reuse exactly profile v32")
            .contains("Post-publication exact v32 verification failed")
            .contains("$existing = Find-ExistingTargetVersion $target.Form")
            .contains("The idempotent draft differs from source and exact target")
            .contains("$draftJson -eq (Get-CanonicalJson $target.Form)")
            .contains("[string]$working.Body.validationState -eq 'VALID'")
            .contains("Assert-PublicationWindow $target.Form $catalogDigest")
            .contains("Production evaluator heads changed while preparing the draft")
            .contains("An exact v32 appeared while preparing the draft")
            .contains("Source v31 is no longer default and no exact v32 exists")
            .contains("Exact v32 exists but is not default")
            .contains("'Idempotency-Key'")
            .contains("'If-Match'")
            .contains("publish-exact-successor-and-make-default")
            .contains("expectedSourceProfileId = $SourceProfileId")
            .contains("expectedSourceVersion = $SourceVersion")
            .contains("$sourceSnapshotDigest = "
                + "[string]$sourceDetail.formFingerprint")
            .contains("expectedSourceSnapshotDigest = "
                + "$sourceSnapshotDigest")
            .doesNotContain(
                "expectedSourceSnapshotDigest = $sourceDigest"
            )
            .contains("expectedSourceDefault = $true")
            .contains("expectedTargetVersion = $ExpectedTargetVersion")
            .contains("expectedActiveEvaluatorCount = $ExpectedBindingCount")
            .contains("expectedActiveEvaluatorCatalogDigest = $catalogDigest")
            .contains("expectedActiveEvaluatorHeads = @(")
            .contains("Get-CatalogHeadRows $productionCatalog")
            .doesNotContain("Invoke-Api -Method POST -Path \"$draftPath/publish\"")
            .doesNotContain("/versions/$targetVersion/make-default")
            .doesNotContain("$defaultSelectionPerformed");

        assertThat(script.indexOf(
            "Assert-PublicationWindow $target.Form $catalogDigest"
        )).isLessThan(script.indexOf(
            "publish-exact-successor-and-make-default"
        ));
        assertThat(script.indexOf(
            "Source v31 is no longer default and no exact v32 exists"
        )).isLessThan(script.indexOf(
            "if (-not $Publish)"
        ));
    }

    @Test
    void acceptsCredentialsOnlyFromTheFixedSecretsFileAndHasNoDatabasePath()
        throws Exception {
        String script = Files.readString(SCRIPT);

        assertThat(script)
            .contains("'.secrets\\push-quality-e2e-admin-password'")
            .contains("The authentication credential must resolve inside .secrets")
            .contains("Authenticated publication is restricted to local HTTP port 8080")
            .contains("[bool]$parsedBaseUrl.IsLoopback")
            .contains("[int]$parsedBaseUrl.Port -ne 8080")
            .contains("[switch]$SensitivePayload")
            .contains("$arguments += @('--data-binary', '@-')")
            .contains("$payloadJson | & curl.exe")
            .contains("}) -SensitivePayload")
            .contains("'/api/v1/auth/me'")
            .contains("[IO.File]::ReadAllText($resolvedPasswordPath)")
            .contains("$password = $null")
            .contains("Remove-Item -LiteralPath $cookieJar")
            .doesNotContain("[string]$Password")
            .doesNotContain("PasswordFile")
            .doesNotContain("docker exec")
            .doesNotContain("psql")
            .doesNotContain("jdbc:")
            .doesNotContain("+ '/login'")
            .doesNotContain("Password = '");
    }

    @Test
    void bootstrapsCsrfBeforeLoginAndStreamsTheSecretOnlyThroughStdin()
        throws Exception {
        String script = Files.readString(SCRIPT);

        int authMe = script.indexOf("'/api/v1/auth/me'");
        int readSecret = script.indexOf(
            "$password = [IO.File]::ReadAllText($resolvedPasswordPath)"
        );
        int login = script.indexOf("-Path '/api/v1/auth/login'");
        int sensitive = script.indexOf("-SensitivePayload", login);
        int clearSecret = script.indexOf("$password = $null", sensitive);
        int stdinPipe = script.indexOf("$payloadJson | & curl.exe");

        assertThat(authMe).isGreaterThanOrEqualTo(0);
        assertThat(readSecret).isGreaterThan(authMe);
        assertThat(login).isGreaterThan(readSecret);
        assertThat(sensitive).isGreaterThan(login);
        assertThat(clearSecret).isGreaterThan(sensitive);
        assertThat(stdinPipe).isGreaterThanOrEqualTo(0);
        assertThat(script)
            .contains("$arguments += @('--data-binary', '@-')")
            .doesNotContain("password.request.json")
            .doesNotContain("login.request.json")
            .doesNotContain("WriteAllText($passwordPath")
            .doesNotContain("Get-Content -LiteralPath $resolvedPasswordPath");
    }

    @Test
    void resumesOnlyPristineOrExactTargetDraftsBeforeFinalAtomicGuard()
        throws Exception {
        String script = Files.readString(SCRIPT);

        int pristine = script.indexOf(
            "$draftJson -eq (Get-CanonicalJson $sourceForm)"
        );
        int exactTarget = script.indexOf(
            "$draftJson -eq (Get-CanonicalJson $target.Form)"
        );
        int rejectDrift = script.indexOf(
            "The idempotent draft differs from source and exact target"
        );
        int alreadyValid = script.indexOf(
            "[string]$working.Body.validationState -eq 'VALID'"
        );
        int validate = script.indexOf("-Path \"$draftPath/validate\"");
        int prePublish = script.indexOf(
            "Assert-PublicationWindow $target.Form $catalogDigest"
        );
        int atomicCommit = script.indexOf(
            "publish-exact-successor-and-make-default",
            prePublish
        );

        assertThat(pristine).isGreaterThanOrEqualTo(0);
        assertThat(exactTarget).isGreaterThan(pristine);
        assertThat(rejectDrift).isGreaterThan(exactTarget);
        assertThat(alreadyValid).isGreaterThan(rejectDrift);
        assertThat(validate).isGreaterThan(alreadyValid);
        assertThat(prePublish).isGreaterThan(validate);
        assertThat(atomicCommit).isGreaterThan(prePublish);
    }

    @Test
    void keepsRemoteValidationReadOnlyAndCommitsOnlyThroughAtomicCommand()
        throws Exception {
        String script = Files.readString(SCRIPT);

        int validationBranch = script.indexOf("if (-not $Publish)");
        int validationExit = script.indexOf("exit 0", validationBranch);
        int draftCreate = script.indexOf(
            "versions/$SourceVersion/drafts",
            validationExit
        );
        int draftPatch = script.indexOf("Invoke-Api -Method PATCH", draftCreate);
        int draftValidate = script.indexOf(
            "-Path \"$draftPath/validate\"",
            draftPatch
        );
        int finalReadOnlyGuard = script.indexOf(
            "Assert-PublicationWindow $target.Form $catalogDigest",
            draftValidate
        );
        int atomicCommit = script.indexOf(
            "publish-exact-successor-and-make-default",
            finalReadOnlyGuard
        );

        assertThat(validationBranch).isGreaterThanOrEqualTo(0);
        assertThat(validationExit).isGreaterThan(validationBranch);
        assertThat(draftCreate).isGreaterThan(validationExit);
        assertThat(draftPatch).isGreaterThan(draftCreate);
        assertThat(draftValidate).isGreaterThan(draftPatch);
        assertThat(finalReadOnlyGuard).isGreaterThan(draftValidate);
        assertThat(atomicCommit).isGreaterThan(finalReadOnlyGuard);
        assertThat(script.substring(validationBranch, validationExit))
            .contains("mutationPerformed = $false")
            .doesNotContain("Invoke-Api -Method POST")
            .doesNotContain("Invoke-Api -Method PATCH");
    }

    @Test
    void offlineModePerformsNeitherNetworkAccessNorMutation() throws Exception {
        ProcessResult result = runScript();

        assertThat(result.exitCode()).isZero();
        assertThat(result.output())
            .containsPattern("\"mode\"\\s*:\\s*\"VALIDATION_ONLY\"")
            .containsPattern("\"networkAccess\"\\s*:\\s*false")
            .containsPattern("\"mutationPerformed\"\\s*:\\s*false")
            .containsPattern("\"sourceVersion\"\\s*:\\s*31")
            .containsPattern("\"targetVersion\"\\s*:\\s*32")
            .containsPattern("\"expectedChangedBindings\"\\s*:\\s*92")
            .containsPattern("\"expectedChangedFormulaWeights\"\\s*:\\s*90")
            .containsPattern("\"expectedChangedVersionFields\"\\s*:\\s*182")
            .contains(".secrets/push-quality-e2e-admin-password");
    }

    @Test
    void rejectsConflictingRemoteModesBeforeAuthentication() throws Exception {
        ProcessResult result = runScript("-ValidateRemote", "-Publish");

        assertThat(result.exitCode()).isNotZero();
        assertThat(result.output())
            .contains("Choose either -ValidateRemote or -Publish")
            .doesNotContain("Unexpected HTTP")
            .doesNotContain("Could not initialize authentication");
    }

    @Test
    void rejectsNonLoopbackBaseUrlBeforeReadingTheSecret() throws Exception {
        ProcessResult result = runScript(
            "-ValidateRemote",
            "-BaseUrl",
            "http://example.com:8080"
        );

        assertThat(result.exitCode()).isNotZero();
        assertThat(result.output())
            .contains("Authenticated publication is restricted to local HTTP port 8080")
            .doesNotContain("Could not initialize authentication")
            .doesNotContain("The fixed .secrets credential file does not exist");
    }

    @Test
    void remoteModeBootstrapsAuthAndStreamsLoginPayloadBeforeAnyCatalogRead()
        throws Exception {
        Path secret = Path.of(
            ".secrets/push-quality-e2e-admin-password"
        );
        Assumptions.assumeTrue(
            Files.isRegularFile(secret),
            "Local contract credential is unavailable"
        );
        Path transcript = Files.createTempFile(
            "push-profile-publisher-curl-",
            ".log"
        );
        try {
            ProcessResult result = runScriptWithMockCurl(transcript);
            List<String> calls = Files.readAllLines(transcript);

            assertThat(result.exitCode()).isNotZero();
            assertThat(result.output())
                .contains("Unexpected HTTP 503 for GET")
                .doesNotContain("The server did not issue an XSRF token")
                .doesNotContain("Unexpected authenticated user");
            assertThat(calls).hasSize(3);
            assertThat(calls.get(0)).isEqualTo("AUTH_ME");
            assertThat(calls.get(1))
                .startsWith("LOGIN|stdinChars=")
                .contains("|dataArg=@-")
                .contains("|csrf=True")
                .contains("|secretInArgs=False")
                .contains("|username=pcqg-e2e-admin");
            assertThat(calls.get(2)).isEqualTo("CATALOG_READ");
            int stdinChars = Integer.parseInt(
                calls.get(1).split("\\|")[1].substring(
                    "stdinChars=".length()
                )
            );
            assertThat(stdinChars).isPositive();
        } finally {
            Files.deleteIfExists(transcript);
        }
    }

    private static ProcessResult runScript(String... arguments)
        throws Exception {
        List<String> command = new ArrayList<>();
        command.add(powerShellExecutable());
        command.addAll(List.of("-NoProfile", "-NonInteractive"));
        if (System.getProperty("os.name").toLowerCase().contains("win")) {
            command.addAll(List.of("-ExecutionPolicy", "Bypass"));
        }
        command.add("-File");
        command.add(SCRIPT.toAbsolutePath().toString());
        command.addAll(Arrays.asList(arguments));

        Process process;
        try {
            process = new ProcessBuilder(command)
                .redirectErrorStream(true)
                .start();
        } catch (IOException unavailable) {
            Assumptions.assumeTrue(
                false,
                "PowerShell is unavailable: " + unavailable
            );
            throw unavailable;
        }
        boolean finished = process.waitFor(30, TimeUnit.SECONDS);
        assertThat(finished).as("PowerShell contract process completed").isTrue();
        String output = new String(
            process.getInputStream().readAllBytes(),
            StandardCharsets.UTF_8
        );
        return new ProcessResult(process.exitValue(), output);
    }

    private static ProcessResult runScriptWithMockCurl(Path transcript)
        throws Exception {
        String transcriptPath = psLiteral(transcript.toAbsolutePath());
        String scriptPath = psLiteral(SCRIPT.toAbsolutePath());
        String harness = """
            function global:curl.exe {
                $global:LASTEXITCODE = 0
                $all = @($args | ForEach-Object { [string]$_ })
                function Value-After([string]$name) {
                    $index = [Array]::IndexOf($all, $name)
                    if ($index -lt 0 -or $index + 1 -ge $all.Count) {
                        return $null
                    }
                    return $all[$index + 1]
                }
                $url = $all[-1]
                $stdinText = @($input) -join [Environment]::NewLine
                if ($url -like '*/api/v1/auth/me') {
                    $jar = Value-After '--cookie-jar'
                    $cookieText = [string]::Join([char]9, @(
                        '127.0.0.1', 'FALSE', '/', 'FALSE', '0',
                        'XSRF-TOKEN', 'test-token'
                    ))
                    [IO.File]::WriteAllText($jar, $cookieText)
                    $authLine = 'AUTH_ME' + [Environment]::NewLine
                    [IO.File]::AppendAllText('%s', $authLine)
                    return
                }
                $response = Value-After '--output'
                $headers = Value-After '--dump-header'
                $headerText = 'HTTP/1.1 200 OK' + [Environment]::NewLine + [Environment]::NewLine
                [IO.File]::WriteAllText($headers, $headerText)
                if ($url -like '*/api/v1/auth/login') {
                    $loginBody = [pscustomobject]@{
                        user = [pscustomobject]@{
                            username = 'pcqg-e2e-admin'
                        }
                    } | ConvertTo-Json -Compress
                    [IO.File]::WriteAllText($response, $loginBody)
                    $dataArg = Value-After '--data-binary'
                    $requestHeaderPath = (Value-After '--header').TrimStart('@')
                    $requestHeaders = [IO.File]::ReadAllText($requestHeaderPath)
                    $csrf = $requestHeaders.Contains('X-XSRF-TOKEN: test-token')
                    $loginPayload = $stdinText | ConvertFrom-Json
                    $secretInArgs = @($all | Where-Object {
                        $_.Contains([string]$loginPayload.password)
                    }).Count -gt 0
                    $loginLine = 'LOGIN|stdinChars=' + $stdinText.Length + '|dataArg=' + $dataArg + '|csrf=' + $csrf + '|secretInArgs=' + $secretInArgs + '|username=' + $loginPayload.username + [Environment]::NewLine
                    [IO.File]::AppendAllText('%s', $loginLine)
                    '200'
                    return
                }
                $errorBody = [pscustomobject]@{
                    code = 'CONTRACT_STOP'
                } | ConvertTo-Json -Compress
                [IO.File]::WriteAllText($response, $errorBody)
                $catalogLine = 'CATALOG_READ' + [Environment]::NewLine
                [IO.File]::AppendAllText('%s', $catalogLine)
                '503'
            }
            & '%s' -ValidateRemote
            """.formatted(
                transcriptPath,
                transcriptPath,
                transcriptPath,
                scriptPath
            );

        Process process = new ProcessBuilder(
            powerShellExecutable(),
            "-NoProfile",
            "-NonInteractive",
            "-ExecutionPolicy",
            "Bypass",
            "-Command",
            harness
        ).redirectErrorStream(true).start();
        boolean finished = process.waitFor(30, TimeUnit.SECONDS);
        assertThat(finished).as("mocked remote contract completed").isTrue();
        String output = new String(
            process.getInputStream().readAllBytes(),
            StandardCharsets.UTF_8
        );
        return new ProcessResult(process.exitValue(), output);
    }

    private static String psLiteral(Path path) {
        return path.toString().replace("'", "''");
    }

    private static String powerShellExecutable() {
        return System.getProperty("os.name").toLowerCase().contains("win")
            ? "powershell.exe"
            : "pwsh";
    }

    private record ProcessResult(int exitCode, String output) {
    }
}
