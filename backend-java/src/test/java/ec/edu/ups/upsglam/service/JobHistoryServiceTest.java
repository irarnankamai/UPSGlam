package ec.edu.ups.upsglam.service;

import ec.edu.ups.upsglam.client.*;
import ec.edu.ups.upsglam.dto.*;
import ec.edu.ups.upsglam.exception.*;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import java.security.MessageDigest;
import java.util.*;
import java.time.Duration;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class JobHistoryServiceTest {
    private final UUID user=UUID.randomUUID(), job=UUID.randomUUID(), owner=UUID.randomUUID();
    private final SupabaseHistoryClient history=mock(SupabaseHistoryClient.class);
    private final SupabaseStorageClient storage=mock(SupabaseStorageClient.class);
    private final JobHistoryService service=new JobHistoryService(history,storage);
    private final byte[] png=Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jRZkAAAAASUVORK5CYII=");
    private final Duration timeout=Duration.ofSeconds(5);
    private String sha(byte[] b) throws Exception {return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));}
    private void authorize(long size,String hash) {when(history.authorizeDownload(job,user)).thenReturn(Mono.just(new DownloadAuthorizationResponse(job,owner,owner+"/"+job+"/result.png","image/png",size,hash,false,true)));}
    private void error(Mono<?> m,int status,String code) {StepVerifier.create(m).expectErrorSatisfies(e->{var x=assertInstanceOf(ProcessingServiceException.class,e);assertEquals(status,x.getHttpStatus());assertEquals(code,x.getCode());}).verify(timeout);}
    @Test void emptyHistory() {when(history.findHistory(user,20,0)).thenReturn(Mono.just(List.of()));StepVerifier.create(service.findHistory(user,20,0)).expectNext(List.of()).expectComplete().verify(timeout);}
    @Test void detailDenied() {when(history.findOwnedJob(job,user)).thenReturn(Mono.error(new ProcessingServiceException(404,"JOB_NOT_FOUND","Denied",job)));error(service.findJob(job,user),404,"JOB_NOT_FOUND");}
    @Test void validDownload() throws Exception {authorize(png.length,sha(png));when(storage.downloadProcessed(owner,job)).thenReturn(Mono.just(png));StepVerifier.create(service.downloadResult(job,user)).assertNext(b->assertArrayEquals(png,b)).expectComplete().verify(timeout);var order=inOrder(history,storage);order.verify(history).authorizeDownload(job,user);order.verify(storage).downloadProcessed(owner,job);}
    @Test void deniedNeverReadsStorage() {when(history.authorizeDownload(job,user)).thenReturn(Mono.error(new ProcessingServiceException(404,"JOB_NOT_FOUND","Denied",job)));error(service.downloadResult(job,user),404,"JOB_NOT_FOUND");verifyNoInteractions(storage);}
    @Test void wrongSize() throws Exception {authorize(png.length+1,sha(png));when(storage.downloadProcessed(owner,job)).thenReturn(Mono.just(png));error(service.downloadResult(job,user),502,"RESULT_INTEGRITY_ERROR");}
    @Test void wrongHash() {authorize(png.length,"0".repeat(64));when(storage.downloadProcessed(owner,job)).thenReturn(Mono.just(png));error(service.downloadResult(job,user),502,"RESULT_INTEGRITY_ERROR");}
    @Test void wrongSignature() throws Exception {byte[] bad=png.clone();bad[0]=0;authorize(bad.length,sha(bad));when(storage.downloadProcessed(owner,job)).thenReturn(Mono.just(bad));error(service.downloadResult(job,user),502,"RESULT_INTEGRITY_ERROR");}
    @Test void emptyStorage() throws Exception {authorize(png.length,sha(png));when(storage.downloadProcessed(owner,job)).thenReturn(Mono.empty());error(service.downloadResult(job,user),502,"RESULT_INTEGRITY_ERROR");}
    @Test void storageUnavailable() throws Exception {authorize(png.length,sha(png));when(storage.downloadProcessed(owner,job)).thenReturn(Mono.error(new SupabaseServiceException(503,"STORAGE_UNAVAILABLE","Unavailable")));error(service.downloadResult(job,user),503,"STORAGE_UNAVAILABLE");}
    @Test void reauthorizesEveryDownload() throws Exception {authorize(png.length,sha(png));when(storage.downloadProcessed(owner,job)).thenReturn(Mono.just(png));var operation=service.downloadResult(job,user);StepVerifier.create(operation).expectNext(png).expectComplete().verify(timeout);StepVerifier.create(operation).expectNext(png).expectComplete().verify(timeout);verify(history,times(2)).authorizeDownload(job,user);}
}
