package com.aiassistant.learning.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import com.aiassistant.learning.common.exception.GlobalExceptionHandler;
import com.aiassistant.learning.common.security.OptionalAuth;
import com.aiassistant.learning.common.security.RequireAdmin;
import com.aiassistant.learning.context.UserContext;
import com.aiassistant.learning.dto.resource.ResourceAdminPageQuery;
import com.aiassistant.learning.dto.resource.ResourcePageQuery;
import com.aiassistant.learning.dto.resource.ResourceStatusRequest;
import com.aiassistant.learning.entity.SysUser;
import com.aiassistant.learning.interceptor.AuthInterceptor;
import com.aiassistant.learning.mapper.SysUserMapper;
import com.aiassistant.learning.service.StudyResourceService;
import com.aiassistant.learning.util.JwtTokenUtil;
import com.aiassistant.learning.vo.page.PageVO;
import com.aiassistant.learning.vo.resource.ResourceVO;
import java.util.List;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class StudyResourceControllerTest {
    private final StudyResourceService service = mock(StudyResourceService.class);
    private MockMvc mvc;

    @BeforeEach
    void configureApi() {
        UserContext.setCurrentUserId(7L);
        mvc = MockMvcBuilders.standaloneSetup(new StudyResourceController(service))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @AfterEach
    void clearContext() {
        UserContext.clear();
    }

    @Test
    void publicPageUsesAuthenticatedUserAndExpectedDefaults() throws Exception {
        when(service.page(eq(7L), any())).thenReturn(PageVO.<ResourceVO>builder()
                .current(1L).size(12L).total(0L).pages(0L).records(List.of()).build());
        mvc.perform(get("/api/resources/page").param("userId", "999"))
                .andExpect(jsonPath("$.code").value(200)).andExpect(jsonPath("$.data.size").value(12));
        ArgumentCaptor<ResourcePageQuery> query = ArgumentCaptor.forClass(ResourcePageQuery.class);
        verify(service).page(eq(7L), query.capture());
        assertEquals(1L, query.getValue().getCurrent());
        assertEquals(12L, query.getValue().getSize());
        assertFalse(query.getValue().getBookmarkedOnly());
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "51", "-1", "not-a-number"})
    void badPageSizeIsRejectedBeforeCallingService(String size) throws Exception {
        mvc.perform(get("/api/resources/page").param("size", size)).andExpect(jsonPath("$.code").value(400));
        verifyNoInteractions(service);
    }

    @Test
    void overlongSearchAndUnknownAdminStatusAreRejected() throws Exception {
        mvc.perform(get("/api/resources/page").param("keyword", "字".repeat(101)))
                .andExpect(jsonPath("$.code").value(400));
        mvc.perform(get("/api/resources/admin/page").param("status", "ANY"))
                .andExpect(jsonPath("$.code").value(400));
        verifyNoInteractions(service);
    }

    @Test
    void resourceKindBindsForBothPublicAndAdminPage() throws Exception {
        mvc.perform(get("/api/resources/page").param("resourceKind", "TEXTBOOK"))
                .andExpect(jsonPath("$.code").value(200));
        ArgumentCaptor<ResourcePageQuery> query = ArgumentCaptor.forClass(ResourcePageQuery.class);
        verify(service).page(eq(7L), query.capture());
        assertEquals("TEXTBOOK", query.getValue().getResourceKind());
        mvc.perform(get("/api/resources/admin/page").param("resourceKind", "REVIEW_PACK"))
                .andExpect(jsonPath("$.code").value(200));
        ArgumentCaptor<ResourceAdminPageQuery> adminQuery = ArgumentCaptor.forClass(ResourceAdminPageQuery.class);
        verify(service).adminPage(eq(7L), adminQuery.capture());
        assertEquals("REVIEW_PACK", adminQuery.getValue().getResourceKind());
        mvc.perform(get("/api/resources/page").param("resourceKind", "EXERCISE_SET"))
                .andExpect(jsonPath("$.code").value(200));
        verify(service, times(2)).page(eq(7L), query.capture());
        assertEquals("EXERCISE_SET", query.getValue().getResourceKind());
    }

    @ParameterizedTest
    @ValueSource(strings = {"BOOK", "textbook", "ALL", ""})
    void invalidResourceKindIsRejectedBeforeAnyServiceCall(String kind) throws Exception {
        mvc.perform(get("/api/resources/page").param("resourceKind", kind))
                .andExpect(jsonPath("$.code").value(400));
        mvc.perform(get("/api/resources/admin/page").param("resourceKind", kind))
                .andExpect(jsonPath("$.code").value(400));
        verifyNoInteractions(service);
    }

    @Test
    void accessModeAndIsbnSearchBindForPublicAndAdminPages() throws Exception {
        mvc.perform(get("/api/resources/page").param("accessMode", "CATALOG_ONLY").param("keyword", "9780306406157"))
                .andExpect(jsonPath("$.code").value(200));
        ArgumentCaptor<ResourcePageQuery> query = ArgumentCaptor.forClass(ResourcePageQuery.class);
        verify(service).page(eq(7L), query.capture());
        assertEquals("CATALOG_ONLY", query.getValue().getAccessMode());
        assertEquals("9780306406157", query.getValue().getKeyword());
        mvc.perform(get("/api/resources/admin/page").param("accessMode", "OPEN_RESOURCE"))
                .andExpect(jsonPath("$.code").value(200));
        ArgumentCaptor<ResourceAdminPageQuery> adminQuery = ArgumentCaptor.forClass(ResourceAdminPageQuery.class);
        verify(service).adminPage(eq(7L), adminQuery.capture());
        assertEquals("OPEN_RESOURCE", adminQuery.getValue().getAccessMode());
    }

    @ParameterizedTest
    @ValueSource(strings = {"catalog_only", "FULL_TEXT", "ALL", ""})
    void invalidAccessModeIsRejectedBeforeAnyServiceCall(String mode) throws Exception {
        mvc.perform(get("/api/resources/page").param("accessMode", mode))
                .andExpect(jsonPath("$.code").value(400));
        mvc.perform(get("/api/resources/admin/page").param("accessMode", mode))
                .andExpect(jsonPath("$.code").value(400));
        verifyNoInteractions(service);
    }

    @Test
    void bookmarkRequiresBooleanAndUsesAuthenticatedOwner() throws Exception {
        mvc.perform(put("/api/resources/11/bookmark").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(jsonPath("$.code").value(400));
        verifyNoInteractions(service);
        mvc.perform(put("/api/resources/11/bookmark").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookmarked\":false,\"userId\":999}"))
                .andExpect(jsonPath("$.code").value(200));
        verify(service).bookmark(7L, 11L, false);
    }

    @Test
    void importReturnsOnlyPrivateMaterialId() throws Exception {
        when(service.importMaterial(7L, 11L)).thenReturn(91L);
        mvc.perform(post("/api/resources/11/import").param("userId", "999"))
                .andExpect(jsonPath("$.code").value(200)).andExpect(jsonPath("$.data.materialId").value(91));
        verify(service).importMaterial(7L, 11L);
    }

    @Test
    void recommendationsPassExplicitPointAndDefaultLimit() throws Exception {
        when(service.recommendations(7L, "链表", 3)).thenReturn(List.of());
        mvc.perform(get("/api/resources/recommendations").param("knowledgePoint", "链表"))
                .andExpect(jsonPath("$.code").value(200));
        verify(service).recommendations(7L, "链表", 3);
    }

    @Test
    void adminOperationsRetainInterceptorGuardAndValidateBody() throws Exception {
        assertNotNull(StudyResourceController.class.getMethod("adminPage", ResourceAdminPageQuery.class)
                .getAnnotation(RequireAdmin.class));
        assertNotNull(StudyResourceController.class.getMethod("updateStatus", Long.class, ResourceStatusRequest.class)
                .getAnnotation(RequireAdmin.class));
        assertNotNull(StudyResourceController.class.getMethod("adminDetail", Long.class).getAnnotation(RequireAdmin.class));
        mvc.perform(put("/api/resources/admin/11/status").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"UNKNOWN\"}"))
                .andExpect(jsonPath("$.code").value(400));
        verifyNoInteractions(service);
    }

    @Test
    void realAuthInterceptorDeniesAnonymousAndRegularUsersBeforeAdminControllerExecutes() throws Exception {
        JwtTokenUtil jwt = mock(JwtTokenUtil.class);
        SysUserMapper users = mock(SysUserMapper.class);
        Claims claims = mock(Claims.class);
        when(claims.getSubject()).thenReturn("7");
        when(jwt.parseToken("unit-test-token")).thenReturn(claims);
        SysUser user = new SysUser();
        user.setId(7L);
        user.setStatus(1);
        user.setRoleCode("USER");
        when(users.selectById(7L)).thenReturn(user);
        MockMvc guarded = MockMvcBuilders.standaloneSetup(new StudyResourceController(service))
                .setControllerAdvice(new GlobalExceptionHandler()).addInterceptors(new AuthInterceptor(jwt, users)).build();
        guarded.perform(get("/api/resources/admin/page")).andExpect(jsonPath("$.code").value(401));
        guarded.perform(get("/api/resources/admin/page").header("Authorization", "Bearer unit-test-token"))
                .andExpect(jsonPath("$.code").value(403));
        guarded.perform(get("/api/resources/admin/11").header("Authorization", "Bearer unit-test-token"))
                .andExpect(jsonPath("$.code").value(403));
        guarded.perform(put("/api/resources/admin/11/status").header("Authorization", "Bearer unit-test-token")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"PUBLISHED\"}"))
                .andExpect(jsonPath("$.code").value(403));
        verifyNoInteractions(service);
        user.setRoleCode("ADMIN");
        guarded.perform(get("/api/resources/admin/11").header("Authorization", "Bearer unit-test-token"))
                .andExpect(jsonPath("$.code").value(200));
        verify(service).adminDetail(7L, 11L);
    }

    @Test
    void hostedFileEndpointUsesOptionalAuthAndDelegatesAccessVerification() throws Exception {
        assertNotNull(StudyResourceController.class.getMethod("hostedFile", String.class, String.class)
                .getAnnotation(OptionalAuth.class));
        JwtTokenUtil jwt = mock(JwtTokenUtil.class);
        SysUserMapper users = mock(SysUserMapper.class);
        Claims claims = mock(Claims.class);
        when(claims.getSubject()).thenReturn("7");
        when(jwt.parseToken("admin-token")).thenReturn(claims);
        SysUser admin = new SysUser();
        admin.setId(7L);
        admin.setStatus(1);
        admin.setRoleCode("ADMIN");
        when(users.selectById(7L)).thenReturn(admin);
        when(service.verifyHostedFileAccess(any(), eq("book-abc123")))
                .thenThrow(new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.NOT_FOUND));

        MockMvc guarded = MockMvcBuilders.standaloneSetup(new StudyResourceController(service))
                .addInterceptors(new AuthInterceptor(jwt, users)).build();
        UserContext.clear();
        guarded.perform(get("/api/resources/files/book-abc123/book.pdf"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNotFound());
        verify(service).verifyHostedFileAccess(null, "book-abc123");

        guarded.perform(get("/api/resources/files/book-abc123/book.pdf")
                        .header("Authorization", "Bearer admin-token"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNotFound());
        verify(service).verifyHostedFileAccess(7L, "book-abc123");
    }

    @Test
    void adminAutofillRequiresAdminAndDelegatesToService() throws Exception {
        assertNotNull(StudyResourceController.class
                .getMethod("adminAutofill", com.aiassistant.learning.dto.resource.AdminResourceAutofillRequest.class)
                .getAnnotation(RequireAdmin.class));

        com.aiassistant.learning.vo.resource.AdminResourceAutofillVO vo =
                com.aiassistant.learning.vo.resource.AdminResourceAutofillVO.builder()
                        .title("数据结构（C语言版）")
                        .subject("计算机")
                        .resourceKind("TEXTBOOK")
                        .author("严蔚敏 / 吴伟民")
                        .difficultyLevel(3)
                        .modelName("deepseek-chat")
                        .build();
        when(service.adminAutofill(eq(7L), any())).thenReturn(vo);

        mvc.perform(post("/api/resources/admin/ai-autofill")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fileName\":\"数据结构.pdf\",\"fileType\":\"PDF\",\"sampleText\":\"严蔚敏 清华大学出版社\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.title").value("数据结构（C语言版）"))
                .andExpect(jsonPath("$.data.author").value("严蔚敏 / 吴伟民"))
                .andExpect(jsonPath("$.data.modelName").value("deepseek-chat"));
        verify(service).adminAutofill(eq(7L), any());
    }

    @Test
    void adminAutofillByIdRequiresAdminAndDelegatesToService() throws Exception {
        assertNotNull(StudyResourceController.class
                .getMethod("adminAutofillById", Long.class,
                        com.aiassistant.learning.dto.resource.AdminResourceAutofillRequest.class)
                .getAnnotation(RequireAdmin.class));

        com.aiassistant.learning.vo.resource.AdminResourceAutofillVO vo =
                com.aiassistant.learning.vo.resource.AdminResourceAutofillVO.builder()
                        .title("操作系统（第4版）")
                        .subject("操作系统")
                        .resourceKind("TEXTBOOK")
                        .author("汤小丹")
                        .modelName("deepseek-chat")
                        .build();
        when(service.adminAutofillById(eq(7L), eq(15L), any())).thenReturn(vo);

        mvc.perform(post("/api/resources/admin/15/ai-autofill")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"existingTitle\":\"操作系统草稿\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.title").value("操作系统（第4版）"))
                .andExpect(jsonPath("$.data.author").value("汤小丹"));
        verify(service).adminAutofillById(eq(7L), eq(15L), any());
    }

    @Test
    void triggerAdminOcrRequiresAdminAndDelegatesToService() throws Exception {
        assertNotNull(StudyResourceController.class
                .getMethod("triggerAdminOcr", Long.class)
                .getAnnotation(RequireAdmin.class));

        ResourceVO vo = ResourceVO.builder()
                .id(15L)
                .title("操作系统")
                .ocrStatus("PENDING")
                .ocrMessage("已手动提交后台本地 OCR 队列")
                .build();
        when(service.triggerAdminOcr(7L, 15L)).thenReturn(vo);

        mvc.perform(post("/api/resources/admin/15/ocr"))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.ocrStatus").value("PENDING"));
        verify(service).triggerAdminOcr(7L, 15L);
    }

    @Test
    void deleteAdminResourceRequiresAdminAndDelegatesToService() throws Exception {
        assertNotNull(StudyResourceController.class
                .getMethod("deleteAdminResource", Long.class)
                .getAnnotation(RequireAdmin.class));

        mvc.perform(delete("/api/resources/admin/15"))
                .andExpect(jsonPath("$.code").value(200));
        verify(service).deleteAdminResource(7L, 15L);
    }

    @Test
    void metadataWithRecordViewFalseSkipsViewIncrement() throws Exception {
        ResourceVO vo = ResourceVO.builder().id(15L).title("操作系统").viewCount(10L).build();
        when(service.detail(7L, 15L, false, false)).thenReturn(vo);

        mvc.perform(get("/api/resources/15/metadata").param("recordView", "false"))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.viewCount").value(10));
        verify(service).detail(7L, 15L, false, false);
    }

    @Test
    void updateAdminResourceRequiresAdminAndDelegatesToService() throws Exception {
        assertNotNull(StudyResourceController.class
                .getMethod("updateAdminResource", Long.class,
                        com.aiassistant.learning.dto.resource.AdminResourceUpdateRequest.class)
                .getAnnotation(RequireAdmin.class));

        ResourceVO updated = ResourceVO.builder()
                .id(15L)
                .title("操作系统（修订版）")
                .subject("操作系统")
                .author("王道论坛")
                .difficultyLevel(4)
                .build();
        when(service.updateAdminResource(eq(7L), eq(15L), any())).thenReturn(updated);

        mvc.perform(put("/api/resources/admin/15")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"操作系统（修订版）\",\"subject\":\"操作系统\",\"author\":\"王道论坛\",\"difficultyLevel\":4}"))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.title").value("操作系统（修订版）"))
                .andExpect(jsonPath("$.data.author").value("王道论坛"));
        verify(service).updateAdminResource(eq(7L), eq(15L), any());
    }
}
