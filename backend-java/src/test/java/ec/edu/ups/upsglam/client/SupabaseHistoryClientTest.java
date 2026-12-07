package ec.edu.ups.upsglam.client;

import ec.edu.ups.upsglam.config.*;
import ec.edu.ups.upsglam.exception.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.*;
import org.springframework.web.reactive.function.client.*;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

class SupabaseHistoryClientTest {
    private final UUID user = UUID.randomUUID(), job = UUID.randomUUID(), other = UUID.randomUUID();
    private final AtomicReference<ClientRequest> captured = new AtomicReference<>();
    private final Duration timeout = Duration.ofSeconds(5);
    private SupabaseHistoryClient client(HttpStatus status, String body) {
        return new SupabaseHistoryClient(WebClient.builder().baseUrl("http://localhost")
            .exchangeFunction(r -> { captured.set(r); return Mono.just(ClientResponse.create(status)
                .header(HttpHeaders.CONTENT_TYPE,"application/json").body(body).build()); }).build(),
            new HttpProperties(5000,30,120), new ProcessingProperties(20971520L,52428800L,4096,4096,2));
    }
    private String row(UUID owner) {
        return """
            [{"id":"%s","user_id":"%s","filter":"gaussian","status":"SUCCESS","created_at":"2026-12-04T12:00:00Z"}]
            """.formatted(job,owner);
    }
    private String auth(UUID owner, boolean own, boolean published, String path) {
        return """
            [{"job_id":"%s","owner_id":"%s","storage_path":"%s","content_type":"image/png","output_bytes":100,"output_sha256":"%s","is_owner":%s,"is_published":%s}]
            """.formatted(job,owner,path,"a".repeat(64),own,published);
    }
    private String path(UUID owner) { return owner+"/"+job+"/result.png"; }
    private SupabaseHistoryClient ok(String body) { return client(HttpStatus.OK,body); }
    private void error(Mono<?> m, int status, String code) {
        StepVerifier.create(m).expectErrorSatisfies(e -> {
            if(e instanceof ProcessingServiceException x) { assertEquals(status,x.getHttpStatus()); assertEquals(code,x.getCode()); }
            else if(e instanceof SupabaseServiceException x) { assertEquals(status,x.getHttpStatus()); assertEquals(code,x.getCode()); }
            else if(e instanceof InputValidationException x) { assertEquals(status,x.getHttpStatus()); assertEquals(code,x.getCode()); }
            else fail("Unexpected exception: "+e);
        }).verify(timeout);
    }
    @Test void historyFiltersOwnerAndPagination() {
        StepVerifier.create(ok(row(user)).findHistory(user,10,2)).assertNext(r -> {assertEquals(1,r.size()); assertEquals(user,r.getFirst().userId());}).expectComplete().verify(timeout);
        String q=captured.get().url().getQuery();
        assertTrue(q.contains("user_id=eq."+user)); assertTrue(q.contains("limit=10")); assertTrue(q.contains("offset=2")); assertTrue(q.contains("order=created_at.desc,id.desc"));
    }
    @Test void emptyHistory() { StepVerifier.create(ok("[]").findHistory(user,20,0)).expectNext(java.util.List.of()).expectComplete().verify(timeout); }
    @Test void rejectsForeignHistory() { error(ok(row(other)).findHistory(user,20,0),502,"INVALID_DATABASE_RESPONSE"); }
    @Test void invalidLimit() { error(ok("[]").findHistory(user,101,0),400,"INVALID_PAGINATION"); assertNull(captured.get()); }
    @Test void invalidOffset() { error(ok("[]").findHistory(user,20,-1),400,"INVALID_PAGINATION"); assertNull(captured.get()); }
    @Test void ownedDetail() { StepVerifier.create(ok(row(user)).findOwnedJob(job,user)).assertNext(r->assertEquals(job,r.id())).expectComplete().verify(timeout); assertTrue(captured.get().url().getQuery().contains("id=eq."+job)); }
    @Test void missingDetail() { error(ok("[]").findOwnedJob(job,user),404,"JOB_NOT_FOUND"); }
    @Test void foreignDetail() { error(ok(row(other)).findOwnedJob(job,user),502,"INVALID_DATABASE_RESPONSE"); }
    @Test void ownerDownload() { StepVerifier.create(ok(auth(user,true,false,path(user))).authorizeDownload(job,user)).assertNext(r->assertTrue(r.isOwner())).expectComplete().verify(timeout); assertEquals(HttpMethod.POST,captured.get().method()); assertEquals("/rest/v1/rpc/authorize_processed_download",captured.get().url().getPath()); }
    @Test void publishedDownload() { StepVerifier.create(ok(auth(other,false,true,path(other))).authorizeDownload(job,user)).assertNext(r->assertTrue(r.isPublished())).expectComplete().verify(timeout); }
    @Test void privateDownload() { error(ok(auth(other,false,false,path(other))).authorizeDownload(job,user),404,"JOB_NOT_FOUND"); }
    @Test void missingAuthorization() { error(ok("[]").authorizeDownload(job,user),404,"JOB_NOT_FOUND"); }
    @Test void inconsistentOwner() { error(ok(auth(other,true,true,path(other))).authorizeDownload(job,user),502,"INVALID_DATABASE_RESPONSE"); }
    @Test void invalidPath() { error(ok(auth(user,true,false,"../result.png")).authorizeDownload(job,user),502,"INVALID_DATABASE_RESPONSE"); }
    @Test void unavailableDatabase() { error(client(HttpStatus.SERVICE_UNAVAILABLE,"{}").findHistory(user,20,0),503,"DATABASE_HTTP_503"); }
}
