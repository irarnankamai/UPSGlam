package ec.edu.ups.upsglam.controller;

import ec.edu.ups.upsglam.security.AuthenticatedUser;
import ec.edu.ups.upsglam.service.JobHistoryService;
import ec.edu.ups.upsglam.exception.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import java.util.*;
import java.time.Duration;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class JobHistoryControllerTest {
    private final UUID user=UUID.randomUUID(), job=UUID.randomUUID();
    private final JobHistoryService service=mock(JobHistoryService.class);
    private final JobHistoryController controller=new JobHistoryController(service);
    private final Authentication auth=UsernamePasswordAuthenticationToken.authenticated(new AuthenticatedUser(user),null,List.of(new SimpleGrantedAuthority("ROLE_USER")));
    private final Duration timeout=Duration.ofSeconds(5);
    private void invalid(Mono<?> m,String code) {StepVerifier.create(m).expectErrorSatisfies(e->{var x=assertInstanceOf(InputValidationException.class,e);assertEquals(400,x.getHttpStatus());assertEquals(code,x.getCode());}).verify(timeout);verifyNoInteractions(service);}
    @Test void historyUsesAuthenticatedIdentity() {when(service.findHistory(user,20,0)).thenReturn(Mono.just(List.of()));StepVerifier.create(controller.history(auth,"20","0")).assertNext(r->{assertEquals(HttpStatus.OK,r.getStatusCode());assertEquals("no-store",r.getHeaders().getCacheControl());assertEquals(List.of(),r.getBody());}).expectComplete().verify(timeout);verify(service).findHistory(user,20,0);}
    @Test void invalidLimit() {invalid(controller.history(auth,"101","0"),"INVALID_PAGINATION");}
    @Test void invalidOffset() {invalid(controller.history(auth,"20","-1"),"INVALID_PAGINATION");}
    @Test void nonNumericPagination() {invalid(controller.history(auth,"abc","0"),"INVALID_PAGINATION");}
    @Test void invalidDetailId() {invalid(controller.jobDetails(auth,"1-1-1-1-1"),"INVALID_JOB_ID");}
    @Test void invalidDownloadId() {invalid(controller.downloadResult(auth,"bad"),"INVALID_JOB_ID");}
    @Test void unauthenticated() {StepVerifier.create(controller.history(null,"20","0")).expectErrorSatisfies(e->assertEquals(HttpStatus.UNAUTHORIZED,assertInstanceOf(ResponseStatusException.class,e).getStatusCode())).verify(timeout);verifyNoInteractions(service);}
    @Test void downloadHeaders() {byte[] bytes={1,2,3};when(service.downloadResult(job,user)).thenReturn(Mono.just(bytes));StepVerifier.create(controller.downloadResult(auth,job.toString())).assertNext(r->{assertEquals(HttpStatus.OK,r.getStatusCode());assertEquals(MediaType.IMAGE_PNG,r.getHeaders().getContentType());assertEquals(bytes.length,r.getHeaders().getContentLength());assertEquals("no-store",r.getHeaders().getCacheControl());assertEquals("nosniff",r.getHeaders().getFirst("X-Content-Type-Options"));assertEquals("inline; filename=\""+job+".png\"",r.getHeaders().getFirst("Content-Disposition"));assertArrayEquals(bytes,r.getBody());}).expectComplete().verify(timeout);}
    @Test void detailDenied() {when(service.findJob(job,user)).thenReturn(Mono.error(new ProcessingServiceException(404,"JOB_NOT_FOUND","Denied",job)));StepVerifier.create(controller.jobDetails(auth,job.toString())).expectErrorSatisfies(e->assertEquals(404,assertInstanceOf(ProcessingServiceException.class,e).getHttpStatus())).verify(timeout);}
}
