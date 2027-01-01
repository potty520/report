package com.reportsys.service;

import com.reportsys.dao.*;
import com.reportsys.model.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class AuthorizationRegressionTest {
    private final AuthzService auth = new AuthzService();
    private final RptTaskAssignMapper assignments = mock(RptTaskAssignMapper.class);

    @BeforeEach
    void fixture() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(2L, null, List.of(new SimpleGrantedAuthority("ROLE_FILL_USER"))));
        ReflectionTestUtils.setField(auth, "rptTaskAssignMapper", assignments);
        ReflectionTestUtils.setField(auth, "sysUserMapper", mock(SysUserMapper.class));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @ParameterizedTest
    @ValueSource(strings={"SUPER_ADMIN", "TEMPLATE_AUDITOR", "TASK_ASSIGNER"})
    void fillIdentityLacksManagementRoles(String role) {
        assertThatThrownBy(() -> auth.requireAnyRole(role)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void noSession() {
        SecurityContextHolder.clearContext();
        assertThatThrownBy(auth::requireUserId).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void ownerScope() {
        assertThatThrownBy(() -> auth.assertDataOwnerOrAdmin(3L)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void noFillAssignment() {
        assertThatThrownBy(() -> auth.assertCanFill(1L,2L)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void auditAssignmentDoesNotGrantFill() {
        assignment("AUDIT",2L);
        assertThatThrownBy(() -> auth.assertCanFill(1L,2L)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void fillAssignmentDoesNotGrantAudit() {
        assignment("FILL",2L);
        assertThatThrownBy(() -> auth.assertCanAudit(1L,3L,2L)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void otherAuditorAssignmentDoesNotGrantAudit() {
        assignment("AUDIT",4L);
        assertThatThrownBy(() -> auth.assertCanAudit(1L,3L,2L)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void assignedFillerPermitted() {
        assignment("FILL",2L);
        assertThatCode(() -> auth.assertCanFill(1L,2L)).doesNotThrowAnyException();
    }

    private void assignment(String type, long user) {
        var assignment = new RptTaskAssign();
        assignment.setAssignType(type);
        assignment.setUserId(user);
        when(assignments.selectByTaskId(1L)).thenReturn(List.of(assignment));
    }
}

