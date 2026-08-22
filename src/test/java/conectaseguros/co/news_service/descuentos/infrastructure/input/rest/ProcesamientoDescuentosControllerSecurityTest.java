package conectaseguros.co.news_service.descuentos.infrastructure.input.rest;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import conectaseguros.co.news_service.common.config.SecurityConfig;
import conectaseguros.co.news_service.common.exceptions.GlobalExceptionHandler;
import conectaseguros.co.news_service.descuentos.application.mapper.DescuentoProcesadoMapper;
import conectaseguros.co.news_service.descuentos.application.service.ConsultaDescuentosProcesadosService;
import conectaseguros.co.news_service.descuentos.application.service.ConsultaProcesamientoService;
import conectaseguros.co.news_service.descuentos.application.service.ProcesarDescuentosService;
import conectaseguros.co.news_service.descuentos.domain.model.EstadoProcesamiento;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Exercises the resource-server filter and method authorization with real Bearer headers. The
 * summary needs only a mocked count fixture because its authorization boundary is independent of
 * persistence; no database or Keycloak fixture is required.
 */
@WebMvcTest(controllers = ProcesamientoDescuentosController.class)
@ContextConfiguration(classes = ProcesamientoDescuentosControllerSecurityTest.TestApplication.class)
@Import({
  SecurityConfig.class,
  GlobalExceptionHandler.class,
  ProcesamientoDescuentosController.class
})
class ProcesamientoDescuentosControllerSecurityTest {

  private static final String SUMMARY_URL = "/api/v1/news/descuentos/procesados/resumen";
  private static final String PROCESS_URL = "/api/v1/news/descuentos/archivos/42/procesar";

  @SpringBootConfiguration
  @EnableAutoConfiguration
  static class TestApplication {}

  @Autowired private MockMvc mockMvc;

  @MockitoBean private ProcesarDescuentosService procesarService;
  @MockitoBean private ConsultaProcesamientoService consultaService;
  @MockitoBean private ConsultaDescuentosProcesadosService consultaDescuentosService;
  @MockitoBean private DescuentoProcesadoMapper descuentoMapper;
  @MockitoBean private JwtDecoder jwtDecoder;

  @Test
  void summary_withoutAuthentication_returns401() throws Exception {
    mockMvc
        .perform(get(SUMMARY_URL).param("periodo", "2025/01").param("seccionalId", "1"))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void summary_withConsultantRole_returns403() throws Exception {
    stubJwt("consultant-token", "CONSULTANT");

    mockMvc
        .perform(
            get(SUMMARY_URL)
                .param("periodo", "2025/01")
                .param("seccionalId", "1")
                .header("Authorization", "Bearer consultant-token"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error").value("Acceso denegado"));

    verify(consultaDescuentosService, never()).contarDescuentosProcesados("2025/01", 1);
  }

  @Test
  void summary_withConsultaRole_returns200() throws Exception {
    stubJwt("consulta-summary-token", "CONSULTA");
    when(consultaDescuentosService.contarDescuentosProcesados("2025/01", 1)).thenReturn(7L);

    mockMvc
        .perform(
            get(SUMMARY_URL)
                .param("periodo", "2025/01")
                .param("seccionalId", "1")
                .header("Authorization", "Bearer consulta-summary-token"))
        .andExpect(status().isOk());

    verify(consultaDescuentosService).contarDescuentosProcesados("2025/01", 1);
  }

  @Test
  void processing_withConsultaRole_returns403() throws Exception {
    stubJwt("consulta-process-token", "CONSULTA");

    mockMvc
        .perform(post(PROCESS_URL).header("Authorization", "Bearer consulta-process-token"))
        .andExpect(status().isForbidden());

    verify(procesarService, never()).procesarArchivo(42L);
  }

  @Test
  void processing_withOperadorRole_isAuthorizedAtMethodBoundary() throws Exception {
    stubJwt("operador-token", "OPERADOR");
    when(consultaService.obtenerEstadoProcesamiento(42L))
        .thenReturn(EstadoProcesamiento.iniciando(0));
    when(consultaService.estaEnProcesamiento(42L)).thenReturn(false);

    mockMvc
        .perform(post(PROCESS_URL).header("Authorization", "Bearer operador-token"))
        .andExpect(status().isAccepted());

    verify(procesarService).procesarArchivo(42L);
  }

  private void stubJwt(String token, String role) {
    Jwt jwt =
        Jwt.withTokenValue(token)
            .header("alg", "none")
            .subject("test-user")
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(60))
            .claim("realm_access", Map.of("roles", List.of(role)))
            .build();
    when(jwtDecoder.decode(token)).thenReturn(jwt);
  }
}
