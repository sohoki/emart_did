package com.common.backoffice.sts.cnt.service;

import java.util.List;

import com.common.backoffice.sts.cnt.mapper.ContentDetailFileInfoManagerMapper;
import com.common.backoffice.sts.cnt.mapper.ContentFileManagerMapper;
import com.common.backoffice.sts.cnt.modals.ContentFileInfo;
import com.common.backoffice.sts.cnt.modals.ContentFileInfoVO;
import egovframework.com.cmm.LoginVO;
import egovframework.com.cmm.service.Globals;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Transactional(readOnly = true)
@RequiredArgsConstructor
@Service
@Slf4j
public class ContentFileInfoManageService  {

	private final ContentFileManagerMapper conFileManager;
	private final ContentDetailFileInfoManagerMapper contentFileDetail;
	private final ContentDetailInfoService contentDetail;
	private final ContentMutimanageService contentMuti;

	public record DeletedLibraryFile(ContentFileInfoVO file, List<ContentFileInfoVO> contents) {}

	public static class FileDeletionRejectedException extends RuntimeException {
		public FileDeletionRejectedException(String message) {
			super(message);
		}
	}

	
	public List<ContentFileInfoVO> selectFilePageListByPagination(
			ContentFileInfoVO searchVO) {
		// TODO Auto-generated method stub
		
		return conFileManager.selectFilePageListByPagination(searchVO);
	}

	
	public List<ContentFileInfoVO> selectFileContentList(String conSeq) {
		// TODO Auto-generated method stub
		return conFileManager.selectFileContentList(conSeq);
	}

	
	public int selectFilePageListByPaginationTotCnt_S(ContentFileInfoVO searchVO) {
		// TODO Auto-generated method stub
		return conFileManager.selectFilePageListByPaginationTotCnt_S(searchVO);
	}

	
	public int selectFileListTotCnt_S(String conSeq) {
		// TODO Auto-generated method stub
		return conFileManager.selectFileListTotCnt_S(conSeq);
	}

	
	public ContentFileInfoVO selectFileDetail(String atchFileId) {
		// TODO Auto-generated method stub
		return conFileManager.selectFileDetail(atchFileId);
	}

	ContentFileInfoVO lockAndSelectLibraryFile(String atchFileId) {
		if (conFileManager.lockLibraryFile(atchFileId) == null) {
			throw new IllegalArgumentException("등록된 파일을 찾을 수 없습니다.");
		}
		return conFileManager.selectFileDetail(atchFileId);
	}

	public boolean isLibraryFileVisible(String atchFileId, LoginVO loginVO) {
		if (loginVO == null || loginVO.getManagerId() == null || loginVO.getManagerId().isBlank()) {
			return false;
		}
		String roleId = loginVO.getRoleId();
		ContentFileInfoVO searchVO = new ContentFileInfoVO();
		searchVO.setAtchFileId(atchFileId);
		searchVO.setAuthorCode(roleId);
		searchVO.setMberId(loginVO.getManagerId());
		if ("ROLE_MHS_ADMIN".equals(roleId) || "ROLE_MHS_USER".equals(roleId)) {
			searchVO.setSearchRegisterId(loginVO.getManagerId());
		}
		return conFileManager.existsVisibleLibraryFile(searchVO);
	}

    public List<ContentFileInfo> selectFileListCombo() throws Exception {
        // TODO Auto-generated method stub
        return conFileManager.selectFileListCombo();
    }


    public List<ContentFileInfoVO> selectBasicFilePageListByPagination(
            ContentFileInfoVO searchVO) throws Exception {
        // TODO Auto-generated method stub
        return conFileManager.selectBasicFilePageListByPagination(searchVO);
    }


    public int selectBasicFilePageListByPaginationTotCnt_S(
            ContentFileInfoVO searchVO) throws Exception {
        // TODO Auto-generated method stub
        return conFileManager.selectBasicFilePageListByPaginationTotCnt_S(searchVO);
    }


    public List<ContentFileInfoVO> selectMediaConnList(
            String atchFileId) throws Exception {
        // TODO Auto-generated method stub
        return conFileManager.selectMediaConnList(atchFileId);
    }


    public List<ContentFileInfoVO> selectBasicFileDetailPageListByPagination(
            ContentFileInfoVO searchVO) throws Exception {
        // TODO Auto-generated method stub
        return conFileManager.selectBasicFileDetailPageListByPagination(searchVO);
    }

    public List<ContentFileInfoVO> selectFileContentPageList(	String detailSeq) throws Exception {
        // TODO Auto-generated method stub
        return conFileManager.selectFileContentPageList(detailSeq);
    }


    public int selectFileContentTotCnt_S(String detailSeq) throws Exception {
        // TODO Auto-generated method stub
        return conFileManager.selectFileContentTotCnt_S(detailSeq);
    }

    public List<ContentFileInfoVO> selectFileContentLstDid(
            ContentFileInfoVO searchVO) throws Exception {
        // TODO Auto-generated method stub
        return conFileManager.selectFileContentLstDid(searchVO);
    }

    @Transactional(readOnly = false)
	public int insertFileManage(ContentFileInfo vo) {
		// TODO Auto-generated method stub
		return vo.getMode().equals(Globals.SAVE_MODE_INSERT) ?
                conFileManager.insertFileManage(vo):
                conFileManager.updateFileManage(vo);
	}

    @Transactional(readOnly = false)
	public int updateFileManage(ContentFileInfo vo) {
		// TODO Auto-generated method stub
		return conFileManager.updateFileManage(vo);
	}

    @Transactional(readOnly = false)
	public int updateFileDetailInfo(ContentFileInfo vo) throws Exception {
		// TODO Auto-generated method stub
		return conFileManager.updateFileDetailInfo(vo);
	}

    @Transactional(readOnly = false)
	public int deleteFileManage(String atchFileId) {
		if (conFileManager.lockLibraryFile(atchFileId) == null) {
			return 0;
		}
		return conFileManager.deleteFileManage(atchFileId);
	}

	@Transactional(rollbackFor = Exception.class)
	public DeletedLibraryFile deleteFileWithConnections(String atchFileId, LoginVO login) throws Exception {
		if (conFileManager.lockLibraryFile(atchFileId) == null || !isLibraryFileVisible(atchFileId, login)) {
			throw new FileDeletionRejectedException("선택한 파일이 없거나 접근 권한이 없습니다.");
		}
		ContentFileInfoVO file = conFileManager.selectFileDetail(atchFileId);
		List<ContentFileInfoVO> contents = conFileManager.selectMediaConnList(atchFileId);
		List<String> conSeqs = contents.stream().map(ContentFileInfoVO::getConSeq).toList();
		if (contentMuti.selectAccessibleContentSeqs(conSeqs, login.getRoleId(), login.getPartId(),
				login.getCenterId()).size() != conSeqs.size()) {
			throw new FileDeletionRejectedException("사용 중인 콘텐츠 전체에 접근할 수 있는 권한이 필요합니다.");
		}

		List<String> detailSeqs = contentFileDetail.lockDetailsUsingFile(atchFileId);
		contentFileDetail.deleteAttachmentsByFileId(atchFileId);
		for (String detailSeq : detailSeqs) {
			contentDetail.updateContentDetailTimeManage(detailSeq);
		}
		if (conFileManager.deleteFileManage(atchFileId) != 1) {
			throw new IllegalStateException("콘텐츠 파일을 삭제하지 못했습니다.");
		}
		return new DeletedLibraryFile(file, contents);
	}


    @Transactional(readOnly = false)
	public int deleteFileConSeq(String conSeq) throws Exception {
		// TODO Auto-generated method stub
		return conFileManager.deleteFileConSeq(conSeq);
	}

	


    @Transactional(readOnly = false)
	public int updateFileManageUseYn(ContentFileInfo vo) throws Exception {
		// TODO Auto-generated method stub
		return conFileManager.updateFileManageUseYn(vo);
	}

	


	
	
	
}
