package app.cashflow.excel;

import app.cashflow.business.Access;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

@RestController
public class ImportController {

    private static final MediaType XLSX =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final Access access;
    private final ImportService imports;

    public ImportController(Access access, ImportService imports) {
        this.access = access;
        this.imports = imports;
    }

    /** A preview unless save=true. */
    @PostMapping(value = "/api/businesses/{business}/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ImportService.Report upload(@AuthenticationPrincipal Long userId, @PathVariable long business,
                                @RequestParam("file") MultipartFile file,
                                @RequestParam(defaultValue = "false") boolean save) throws IOException {
        access.require(business, userId, Access.Role.STAFF);
        return imports.run(business, userId, ExcelFile.read(file.getBytes()), save);
    }

    /** Holds no data, so a plain download link can fetch it without signing in. */
    @GetMapping("/api/public/import-template.xlsx")
    ResponseEntity<byte[]> template() {
        return ResponseEntity.ok()
                .contentType(XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("import-template.xlsx").build().toString())
                .body(Template.build());
    }
}
