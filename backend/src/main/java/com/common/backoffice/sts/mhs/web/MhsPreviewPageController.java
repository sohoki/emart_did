package com.common.backoffice.sts.mhs.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * 문화센터(MHS) 룸 단말의 레거시 화면 주소에 mhsPreView.html을 제공한다.
 * 화면은 주소에 따라 device/preview.do 또는 device/previewJson.do에서 데이터를 조회한다.
 */
@Slf4j
@RestController
@Tag(name = "MhsPreviewPageController", description = "문화센터 룸 단말 화면 레거시 주소 호환")
public class MhsPreviewPageController {

	private static final String PAGE_PATH = "/preview/mhsPreView.html";

	@Operation(summary = "문화센터 룸 단말 화면(레거시 주소)", description = "mhsMonitorcd(필수), searchDay(선택, YYYYMMDD) 쿼리 파라미터로 화면 표시. 인증 불필요.")
	@RequestMapping(value = {"/backoffice/sub/roomManage/preView.do", "/backoffice/sub/roomManage/preViewJson.do"},
			produces = MediaType.TEXT_HTML_VALUE + ";charset=UTF-8")
	public ResponseEntity<String> preView(HttpServletRequest request) {
		try (InputStream in = getClass().getResourceAsStream(PAGE_PATH)) {
			if (in == null) {
				log.error("단말 화면 리소스 누락(classpath:{})", PAGE_PATH);
				return ResponseEntity.status(HttpStatus.NOT_FOUND).body("preView page not found");
			}
			String monitorCode = HtmlUtils.htmlEscape(Objects.toString(request.getParameter("mhsMonitorcd"), ""));
			String searchDay = HtmlUtils.htmlEscape(Objects.toString(request.getParameter("searchDay"), ""));
			String html = new String(in.readAllBytes(), StandardCharsets.UTF_8)
					.replace("value=\"{{mhsMonitorcd}}\"", "value=\"" + monitorCode + "\"")
					.replace("id=\"searchDay\" value=\"{{searchDay}}\"", "id=\"searchDay\" value=\"" + searchDay + "\"");
			return ResponseEntity.ok(html);
		} catch (Exception e) {
			log.error("preView error: {}", e.toString());
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body("preView error");
		}
	}
}
