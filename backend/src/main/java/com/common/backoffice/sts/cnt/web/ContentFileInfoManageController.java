package com.common.backoffice.sts.cnt.web;

import java.nio.file.Paths;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.common.backoffice.bas.uni.service.UtilInfoService;
import com.common.backoffice.sts.cnt.modals.ContentFileInfo;
import com.common.backoffice.sts.cnt.modals.ContentFileInfoVO;
import com.common.backoffice.sts.cnt.service.ContentFileInfoManageService;
import com.common.backoffice.sts.cnt.service.ContentFileInfoManageService.DeletedLibraryFile;
import com.common.backoffice.sts.cnt.service.ContentFileInfoManageService.FileDeletionRejectedException;
import com.common.backoffice.sts.cnt.service.ContentScreenPublishService;
import com.common.backoffice.util.service.AuthHelper;
import egovframework.com.cmm.EgovMessageSource;
import egovframework.com.cmm.LoginVO;
import egovframework.com.cmm.ResponseCode;
import egovframework.com.cmm.service.Globals;
import egovframework.com.cmm.service.ResultVO;
import egovframework.com.cmm.util.ResultHelper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.egovframe.rte.fdl.property.EgovPropertyService;
import org.egovframe.rte.ptl.mvc.tags.ui.pagination.PaginationInfo;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.common.backoffice.util.service.fileMultiService;
import com.common.backoffice.util.service.VideoMediaService;

/**
 * 콘텐츠 파일(이미지/영상/음원) 라이브러리 관리 API.
 * 레거시(emart_cms3.2.1) egovframework.let.sts.cnt.web.ContentFileInfoManageController를
 * 참조해서 did_emart(REST + JWT + tb_contentfileinfo/lettnfiledetail, postgresql) 기준으로
 * 리팩토링함.
 *
 * 원본 대비 변경된 부분:
 * - 세션 기반 LoginVO → JWT(AuthHelper) 기반 인증
 * - 원본은 같은 조회 로직(mediaType/notConType 필터 페이징 조회)을 4개 엔드포인트로 중복 구현했음
 *   (mediaLst.do, jsonContentLst.do, jsonDetailContentLst.do, playContentList.do/brodContentPlayList.do)
 *   → `POST /list.do` 하나로 통합(파라미터로 mediaType/notConType/fileGubun/searchCondition/
 *   searchKeyword 전달)
 * - mediaUpadateUseYn(단건 useYn 변경)과 playContentStateChange(다건 useYn 변경)도 다건 처리
 *   하나(`POST /useYnBulk.do`)로 통합(단건은 배열 크기 1로 호출)
 * - 존재하지 않는 egovframework.let.utl.fcc.service.FileUpladController 의존 제거,
 *   fileMultiService.deleteFile로 통일
 * - fileView.do(JSP 뷰 전용, fileDetail.do와 데이터 동일)는 제외
 * - contentTotalCnt.do(리스트 API의 totalCnt와 중복)는 제외
 */
@Slf4j
@RequiredArgsConstructor
@RestController
@RequestMapping("/api/backoffice/sub/conManage/file")
@Tag(name = "ContentFileInfoManageController", description = "콘텐츠 파일(이미지/영상/음원) 라이브러리 관리")
public class ContentFileInfoManageController {

	@Value("${Common.filePath}")
	private String filePath;

	@Resource(name = "propertiesService")
	protected EgovPropertyService propertiesService;

	@Resource(name = "egovMessageSource")
	protected EgovMessageSource egovMessageSource;

	private final ContentFileInfoManageService conFileService;
	private final ContentScreenPublishService contentScreenPublish;
	private final fileMultiService uploadFile;
	private final VideoMediaService videoMedia;

	public record DeleteWithConnectionsRequest(String atchFileId) {}

	private record ContentPublishResult(String conSeq, String conNm, String status) {}

	/** 조회 쿼리의 mediaType 'MEDIA' 판별 기준과 동일한 확장자 */
	private static final java.util.Set<String> VIDEO_EXTENSIONS = java.util.Set.of("mp4", "avi", "mpeg");
	/** 조회 쿼리의 mediaType 'IMAGE' 판별 기준과 동일한 확장자 */
	private static final java.util.Set<String> IMAGE_EXTENSIONS = java.util.Set.of("jpg", "jpeg", "gif", "png", "bmp");

	@Operation(summary = "콘텐츠 파일 리스트 조회",
            description = "mediaType(IMAGE/MEDIA/MUSIC)/notConType/fileGubun/검색조건으로 페이징 조회합니다.",
            tags = {"ContentFileInfoManageController"}
    )
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "성공"),
            @ApiResponse(responseCode = "500", description = "실패")
    })
	@PostMapping("/list.do")
	public ResultVO selectFilePageListByPagination(@RequestBody ContentFileInfoVO searchVO,
                                                   HttpServletRequest request) throws Exception {
		ResultVO resultVO = new ResultVO();
		try {
			if (!AuthHelper.isAuthenticated(resultVO)) return resultVO;

            LoginVO vo = AuthHelper.getLoginVO();
            searchVO.setAuthorCode(vo.getRoleId());
            searchVO.setMberId(vo.getManagerId());
            // 문화센터(MHS) 계정은 본인이 등록한 콘텐츠만 보이게 한다(편성 화면 미디어 리스트/파일 라이브러리 공통)
            boolean isMhsRole = "ROLE_MHS_ADMIN".equals(vo.getRoleId()) || "ROLE_MHS_USER".equals(vo.getRoleId());
            searchVO.setSearchRegisterId(isMhsRole ? vo.getManagerId() : "");

            searchVO.setMediaType(UtilInfoService.NVLObj(searchVO.getMediaType(),""));
            searchVO.setNotConType(UtilInfoService.NVLObj(searchVO.getNotConType(),""));
            searchVO.setFileGubun(UtilInfoService.NVLObj(searchVO.getFileGubun(),""));


			if (searchVO.getPageUnit() <= 0) {
				searchVO.setPageUnit(propertiesService.getInt(Globals.PAGE_UNIT));
			}
			searchVO.setPageSize(propertiesService.getInt(Globals.PAGE_SIZE));

			PaginationInfo paginationInfo = new PaginationInfo();
			paginationInfo.setCurrentPageNo(searchVO.getPageIndex());
			paginationInfo.setRecordCountPerPage(searchVO.getPageUnit());
			paginationInfo.setPageSize(searchVO.getPageSize());

			searchVO.setFirstIndex(paginationInfo.getFirstRecordIndex());
			searchVO.setLastIndex(paginationInfo.getLastRecordIndex());
			searchVO.setRecordCountPerPage(paginationInfo.getRecordCountPerPage());

			List<ContentFileInfoVO> list = conFileService.selectFilePageListByPagination(searchVO);
			int totCnt = conFileService.selectFilePageListByPaginationTotCnt_S(searchVO);
			paginationInfo.setTotalRecordCount(totCnt);

			Map<String, Object> resultMap = new HashMap<>();
			resultMap.put(Globals.JSON_RETURN_RESULT_LIST, list);
			resultMap.put(Globals.STATUS_REGINFO, searchVO);
			resultMap.put(Globals.PAGE_TOTAL_COUNT, totCnt);
			resultMap.put(Globals.PAGE_INFO, paginationInfo);
			ResultHelper.setSuccess(resultVO, resultMap);
		} catch (Exception e) {
			ResultHelper.setFailResult(resultVO, "selectFilePageListByPagination", e, egovMessageSource);
		}
		return resultVO;
	}

	@Operation(summary = "콘텐츠 상세페이지에 연결된 파일 목록 조회", description = "detailSeq(콘텐츠 상세페이지 순번)에 연결된 파일 목록을 순서대로 반환합니다.")
	@GetMapping("/byDetail.do")
	public ResultVO selectFileContentPageList(@RequestParam("detailSeq") String detailSeq, HttpServletRequest request) throws Exception {
		ResultVO resultVO = new ResultVO();
		try {
			if (!AuthHelper.isAuthenticated(resultVO)) return resultVO;
			ResultHelper.setSuccess(resultVO, conFileService.selectFileContentPageList(detailSeq), Globals.JSON_RETURN_RESULT_LIST);
		} catch (Exception e) {
			ResultHelper.setFailResult(resultVO, "selectFileContentPageList", e, egovMessageSource);
		}
		return resultVO;
	}

	@Operation(summary = "콘텐츠 파일 상세 조회")
	@GetMapping("/{atchFileId}.do")
	public ResultVO selectFileDetail(@Parameter(description = "첨부파일 ID") @PathVariable("atchFileId") String atchFileId,
									  HttpServletRequest request) throws Exception {
		ResultVO resultVO = new ResultVO();
		try {
			if (!AuthHelper.isAuthenticated(resultVO)) return resultVO;
			ContentFileInfoVO detail = conFileService.selectFileDetail(atchFileId);
			if (detail != null) {
				ResultHelper.setSuccess(resultVO, detail, Globals.JSON_RETURN_RESULT);
			} else {
				resultVO.setResultCode(ResponseCode.SERVER_ERROR.getCode());
				resultVO.setResultCodeInfo(Globals.STATUS_FAIL);
				resultVO.setResultMessage(egovMessageSource.getMessage("fail.common.select"));
			}
		} catch (Exception e) {
			ResultHelper.setFailResult(resultVO, "selectFileDetail", e, egovMessageSource);
		}
		return resultVO;
	}

	@Operation(summary = "콘텐츠 파일 연결 현황 확인", description = "해당 파일을 사용 중인 콘텐츠(멀티페이지) 목록/건수를 반환합니다.")
	@GetMapping("/connCheck.do")
	public ResultVO selectMediaConnList(@RequestParam("atchFileId") String atchFileId, HttpServletRequest request) throws Exception {
		ResultVO resultVO = new ResultVO();
		try {
			if (!AuthHelper.isAuthenticated(resultVO)) return resultVO;
			ResultHelper.setSuccess(resultVO, conFileService.selectMediaConnList(atchFileId), Globals.JSON_RETURN_RESULT_LIST);
		} catch (Exception e) {
			ResultHelper.setFailResult(resultVO, "selectMediaConnList", e, egovMessageSource);
		}
		return resultVO;
	}

	@Operation(summary = "콘텐츠 파일 상세정보(재생시간/크기) 갱신", description = "브라우저에서 측정한 재생시간(playTime)/가로세로 크기를 저장합니다.")
	@PostMapping("/detailUpdate.do")
	public ResultVO updateFileDetailInfo(@RequestBody ContentFileInfo vo, HttpServletRequest request) throws Exception {
		ResultVO resultVO = new ResultVO();
		try {
			if (!AuthHelper.isAuthenticated(resultVO)) return resultVO;
			if (vo.getPlayTime() != null && !vo.getPlayTime().isBlank()) {
				double playTimeSec = Double.parseDouble(vo.getPlayTime());
				vo.setPlayTime(Integer.toString((int) playTimeSec));
			}
			int ret = conFileService.updateFileDetailInfo(vo);
			ResultHelper.setCudResult(resultVO, ret, "success.common.update", egovMessageSource);
		} catch (Exception e) {
			ResultHelper.setFailResult(resultVO, "updateFileDetailInfo", e, egovMessageSource);
		}
		return resultVO;
	}

	@Operation(summary = "콘텐츠 파일 다건 업로드", description = "미디어 라이브러리에 새 파일을 등록합니다. mediaType은 저장 안 하고 조회 시 확장자 기준으로 자동 판별됩니다.")
	@PostMapping("/upload.do")
	public ResultVO uploadFileManage(@RequestParam("files") List<MultipartFile> files, HttpServletRequest request) throws Exception {
		ResultVO resultVO = new ResultVO();
		try {
			if (!AuthHelper.isAuthenticated(resultVO)) return resultVO;
			LoginVO loginVO = AuthHelper.getLoginVO();

			// 레거시(FileUpladController)와 동일: 물리 저장 = filePath/{yyyyMM}/, DB = filePath + {yyyyMM}/
			// 조회 쿼리에서 마지막 "upload/" 뒤만 잘라 /{yyyyMM}/ 로 내려주므로 화면은 /upload/{yyyyMM}/파일 로 접근
			String yyyyMM = new SimpleDateFormat("yyyyMM").format(new Date());
			String relDir = filePath + "/" + yyyyMM + "/";
			String targetDir = Paths.get(filePath, yyyyMM).toString();

			int successCount = 0;
			for (MultipartFile file : files) {
				fileMultiService.FileUploadResult uploaded = uploadFile.uploadFile(file, targetDir);
				if (uploaded == null) {
					continue;
				}

				String savedName = uploaded.savedFileName();
				int dot = savedName.lastIndexOf('.');
				String atchFileId = (dot != -1) ? savedName.substring(0, dot) : savedName;
				String fileExtsn = (dot != -1) ? savedName.substring(dot + 1) : "";

				ContentFileInfo vo = new ContentFileInfo();
				vo.setMode(Globals.SAVE_MODE_INSERT);
				vo.setAtchFileId(atchFileId);
				vo.setFileStreCours(relDir);
				vo.setStreFileNm(savedName);
				vo.setOrignlFileNm(uploaded.originalFileName());
				vo.setFileExtsn(fileExtsn);
				vo.setFileSize(String.valueOf(file.getSize()));
				vo.setConSeq("0");
				// 동영상이면 ffmpeg로 썸네일 + 재생시간 + 해상도 자동 추출 (실패해도 업로드는 진행)
				if (VIDEO_EXTENSIONS.contains(fileExtsn.toLowerCase())) {
					VideoMediaService.VideoInfo video = videoMedia.createThumbnailAndInfo(targetDir, savedName);
					vo.setFileThumnail(video.thumbnailName());
					vo.setPlayTime(video.playTime());
					vo.setFileWidth(video.width());
					vo.setFileHeight(video.height());
				} else if (IMAGE_EXTENSIONS.contains(fileExtsn.toLowerCase())) {
					vo.setPlayTime("30");
					// 이미지는 해상도(가로/세로)를 직접 읽어 저장 — 화면 상세 관리의 "상세정보" 표시용
					int[] size = readImageSize(Paths.get(targetDir, savedName).toFile());
					if (size != null) {
						vo.setFileWidth(String.valueOf(size[0]));
						vo.setFileHeight(String.valueOf(size[1]));
					}
				}
				vo.setGroupId(loginVO.getPartId());
				// 이용자 권한은 점포(CENTER_ID) 기준으로 파일을 조회하므로 업로드 시 점포도 함께 저장
				vo.setCenterId(loginVO.getCenterId());
				vo.setFrstRegisterId(loginVO.getManagerId());

				int ret = conFileService.insertFileManage(vo);
				if (ret > 0) {
					successCount++;
				}
			}

			Map<String, Object> resultMap = new HashMap<>();
			resultMap.put("successCount", successCount);
			resultMap.put("totalCount", files.size());
			ResultHelper.setSuccess(resultVO, resultMap);
		} catch (Exception e) {
			ResultHelper.setFailResult(resultVO, "uploadFileManage", e, egovMessageSource);
		}
		return resultVO;
	}

	@Operation(summary = "콘텐츠 파일 사용여부 일괄 변경", description = "atchFileIds에 담긴 파일들의 사용여부(useYn)를 한 번에 변경합니다. 단건 변경도 배열 크기 1로 호출합니다.")
	@PostMapping("/useYnBulk.do")
	public ResultVO updateFileManageUseYnBulk(@RequestBody Map<String, Object> body, HttpServletRequest request) throws Exception {
		ResultVO resultVO = new ResultVO();
		try {
			if (!AuthHelper.isAuthenticated(resultVO)) return resultVO;
			@SuppressWarnings("unchecked")
			List<String> atchFileIds = (List<String>) body.getOrDefault("atchFileIds", new ArrayList<>());
			String useYn = String.valueOf(body.get("useYn"));

			int ret = 0;
			for (String atchFileId : atchFileIds) {
				ContentFileInfo fileInfo = new ContentFileInfo();
				fileInfo.setAtchFileId(atchFileId);
				fileInfo.setUseYn(useYn);
				ret = conFileService.updateFileManageUseYn(fileInfo);
			}
			ResultHelper.setCudResult(resultVO, ret, "success.common.update", egovMessageSource);
		} catch (Exception e) {
			ResultHelper.setFailResult(resultVO, "updateFileManageUseYnBulk", e, egovMessageSource);
		}
		return resultVO;
	}

	@Operation(summary = "콘텐츠 파일 단건 삭제", description = "DB 레코드와 실제 파일(+썸네일)을 함께 삭제합니다.")
	@DeleteMapping("/{atchFileId}.do")
	public ResultVO deleteFileManage(@Parameter(description = "첨부파일 ID") @PathVariable("atchFileId") String atchFileId,
									  HttpServletRequest request) throws Exception {
		ResultVO resultVO = new ResultVO();
		try {
			if (!AuthHelper.isAuthenticated(resultVO)) return resultVO;
			ContentFileInfo fileInfo = conFileService.selectFileDetail(atchFileId);
			int ret = conFileService.deleteFileManage(atchFileId);
			if (ret > 0 && fileInfo != null) {
				deletePhysicalFile(fileInfo);
			}
			ResultHelper.setCudResult(resultVO, ret, "success.common.delete", egovMessageSource);
		} catch (Exception e) {
			ResultHelper.setFailResult(resultVO, "deleteFileManage", e, egovMessageSource);
		}
		return resultVO;
	}

	@Operation(summary = "편성된 콘텐츠 파일 삭제 및 스케줄 재전송",
			description = "파일의 모든 편성을 제거하고 영향받은 콘텐츠의 화면을 재생성한 뒤 전송을 등록합니다.")
	@PostMapping("/deleteWithConnections.do")
	public ResultVO deleteWithConnections(@RequestBody DeleteWithConnectionsRequest request) {
		ResultVO resultVO = new ResultVO();
		if (!AuthHelper.isAuthenticated(resultVO)) return resultVO;
		if (request.atchFileId() == null || request.atchFileId().isBlank()) {
			ResultHelper.setCudResult(resultVO, ResponseCode.INPUT_CHECK_ERROR.getCode(), Globals.STATUS_FAIL,
					"삭제할 파일을 선택해 주세요.");
			return resultVO;
		}

		try {
			DeletedLibraryFile deleted = conFileService.deleteFileWithConnections(request.atchFileId(), AuthHelper.getLoginVO());
			List<String> conSeqs = deleted.contents().stream().map(ContentFileInfoVO::getConSeq).toList();
			Map<String, String> statuses = contentScreenPublish.publish(conSeqs);
			deletePhysicalFile(deleted.file());
			List<ContentPublishResult> results = deleted.contents().stream()
					.map(content -> new ContentPublishResult(content.getConSeq(), content.getConNm(),
							statuses.get(content.getConSeq())))
					.toList();
			ResultHelper.setSuccess(resultVO, results, Globals.JSON_RETURN_RESULT_LIST);
		} catch (FileDeletionRejectedException e) {
			ResultHelper.setCudResult(resultVO, ResponseCode.INPUT_CHECK_ERROR.getCode(), Globals.STATUS_FAIL, e.getMessage());
		} catch (Exception e) {
			ResultHelper.setFailResult(resultVO, "deleteWithConnections", e, egovMessageSource);
		}
		return resultVO;
	}

	@Operation(summary = "콘텐츠 파일 일괄 삭제(음원 리스트 등)", description = "atchFileIds에 담긴 파일들을 DB+실파일 함께 삭제합니다.")
	@PostMapping("/deleteBulk.do")
	public ResultVO deleteFileManageBulk(@RequestBody Map<String, Object> body, HttpServletRequest request) throws Exception {
		ResultVO resultVO = new ResultVO();
		try {
			if (!AuthHelper.isAuthenticated(resultVO)) return resultVO;
			@SuppressWarnings("unchecked")
			List<String> atchFileIds = (List<String>) body.getOrDefault("atchFileIds", new ArrayList<>());

			int ret = 0;
			for (String atchFileId : atchFileIds) {
				ContentFileInfo fileInfo = conFileService.selectFileDetail(atchFileId);
				ret = conFileService.deleteFileManage(atchFileId);
				if (ret > 0 && fileInfo != null) {
					deletePhysicalFile(fileInfo);
				}
			}
			ResultHelper.setCudResult(resultVO, ret, "success.common.delete", egovMessageSource);
		} catch (Exception e) {
			ResultHelper.setFailResult(resultVO, "deleteFileManageBulk", e, egovMessageSource);
		}
		return resultVO;
	}

	private void deletePhysicalFile(ContentFileInfo fileInfo) {
		try {
			uploadFile.deleteFile(fileInfo.getFileStreCours() + fileInfo.getStreFileNm(), filePath);
			log.info("콘텐츠 파일 삭제: {}{}", fileInfo.getFileStreCours(), fileInfo.getStreFileNm());
			if ("MEDIA".equals(fileInfo.getMediaType()) && fileInfo.getFileThumnail() != null) {
				uploadFile.deleteFile(fileInfo.getFileStreCours() + fileInfo.getFileThumnail(), filePath);
			}
		} catch (Exception e) {
			log.debug("콘텐츠 파일 실파일 삭제 실패: {}", e.toString());
		}
	}

	/**
	 * 이미지 파일의 가로/세로(px)를 읽는다. 헤더만 읽어 전체 디코딩 없이 크기만 구함.
	 * 읽을 수 없는 형식이거나 실패하면 null (업로드는 그대로 진행)
	 */
	private int[] readImageSize(java.io.File imageFile) {
		try (javax.imageio.stream.ImageInputStream in = javax.imageio.ImageIO.createImageInputStream(imageFile)) {
			if (in == null) return null;
			java.util.Iterator<javax.imageio.ImageReader> readers = javax.imageio.ImageIO.getImageReaders(in);
			if (!readers.hasNext()) return null;
			javax.imageio.ImageReader reader = readers.next();
			try {
				reader.setInput(in);
				return new int[] { reader.getWidth(0), reader.getHeight(0) };
			} finally {
				reader.dispose();
			}
		} catch (Exception e) {
			log.debug("이미지 해상도 읽기 실패: {}", imageFile, e);
			return null;
		}
	}
}
