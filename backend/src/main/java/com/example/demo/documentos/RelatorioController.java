package com.example.demo.documentos;

import com.example.demo.shared.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/criancas/{childId}/relatorios")
public class RelatorioController {
    private final RelatoriosRegistros service;

    public RelatorioController(RelatoriosRegistros service) {
        this.service = service;
    }

    @GetMapping
    public ResponseEntity<RelatoriosRegistros.Listagem> list(@PathVariable UUID childId, Authentication auth) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.list(childId, CurrentUser.id(auth)));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ReportRequestId request(@PathVariable UUID childId, @Valid @RequestBody ReportRequest request, Authentication auth) {
        return new ReportRequestId(service.request(childId, CurrentUser.id(auth), request.meses(), Boolean.TRUE.equals(request.usarIa())));
    }

    @GetMapping("/{reportId}")
    public ResponseEntity<RelatoriosRegistros.Documento> get(@PathVariable UUID childId, @PathVariable UUID reportId,
                                                            Authentication auth) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.get(childId, reportId, CurrentUser.id(auth)));
    }

    @DeleteMapping("/{reportId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID childId, @PathVariable UUID reportId, Authentication auth) {
        service.delete(childId, reportId, CurrentUser.id(auth));
    }

    public record ReportRequest(@Min(1) @Max(6) int meses, Boolean usarIa) {}
    public record ReportRequestId(UUID id) {}
}
