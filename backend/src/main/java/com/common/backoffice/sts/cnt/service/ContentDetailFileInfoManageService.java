package com.common.backoffice.sts.cnt.service;



import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

import com.common.backoffice.sts.cnt.mapper.ContentDetailFileInfoManagerMapper;
import com.common.backoffice.sts.cnt.modals.ContentDetailFileInfo;
import com.common.backoffice.sts.cnt.modals.ContentDetailFileInfoVO;
import com.common.backoffice.sts.cnt.modals.ContentDetailInfo;
import com.common.backoffice.sts.cnt.modals.ContentFileInfoVO;
import egovframework.com.cmm.LoginVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;


@Transactional(readOnly = true)
@RequiredArgsConstructor
@Service
@Slf4j
public class ContentDetailFileInfoManageService  {

	
	private final ContentDetailFileInfoManagerMapper contentFileDetail;
	private final ContentFileInfoManageService fileLibrary;
	private final ContentDetailInfoService contentDetail;
	
	
	
	public List<ContentDetailFileInfoVO> selectContentDetailFileLst(
			ContentDetailFileInfoVO searchVO) throws Exception {
		// TODO Auto-generated method stub
		return contentFileDetail.selectContentDetailFileLst(searchVO);
	}

	
	public int selectPageSeqCheckFilePageCnt(ContentDetailFileInfoVO searchVO)
			throws Exception {
		// TODO Auto-generated method stub
		return contentFileDetail.selectPageSeqCheckFilePageCnt(searchVO);
	}
    public int selectMaxfileSeq(ContentDetailFileInfo vo)
            throws Exception {
        // TODO Auto-generated method stub
        return contentFileDetail.selectMaxfileSeq(vo);
    }
    public ContentDetailFileInfoVO selectContentDetailFileInfoFileSeq(String fileSeq) throws Exception {
        // TODO Auto-generated method stub
        return contentFileDetail.selectContentDetailFileInfoFileSeq(fileSeq);
    }
    public String selectDetailContentSumTime(String detailSeq) throws Exception {
        // TODO Auto-generated method stub
        return contentFileDetail.selectDetailContentSumTime(detailSeq);
    }
    public int selectTimeIntevalNullCheck(String conSeq) throws Exception {
        // TODO Auto-generated method stub
        return contentFileDetail.selectTimeIntevalNullCheck(conSeq);
    }

    public ContentDetailFileInfoVO selectContentDetailFileInfo(String atchFileId)
            throws Exception {
        // TODO Auto-generated method stub
        return contentFileDetail.selectContentDetailFileInfo(atchFileId);
    }

    public boolean canAttachLibraryFile(String atchFileId, LoginVO loginVO) {
        return fileLibrary.isLibraryFileVisible(atchFileId, loginVO);
    }

    @Transactional(rollbackFor = Exception.class)
    public boolean attachLibraryFileToFirstPage(String conSeq, String atchFileId) throws Exception {
        // Lock the parent before creating its first pages, even when there is no page to lock yet.
        String configuredPageCount = contentFileDetail.selectConfiguredPageCountForUpdate(conSeq);
        if (configuredPageCount == null) {
            return false;
        }

        String detailSeq = contentFileDetail.selectFirstDetailSeqForUpdate(conSeq);
        if (detailSeq == null) {
            int pageCount = Integer.parseInt(configuredPageCount);
            if (pageCount <= 0) {
                return false;
            }
            for (int pageIndex = 0; pageIndex < pageCount; pageIndex++) {
                ContentDetailInfo page = new ContentDetailInfo();
                page.setConSeq(conSeq);
                page.setDetailOrder(Integer.toString(pageIndex));
                if (contentDetail.insertContentDetailManage(page) != 1) {
                    throw new IllegalStateException("콘텐츠 상세페이지를 생성하지 못했습니다.");
                }
            }
            detailSeq = contentFileDetail.selectFirstDetailSeqForUpdate(conSeq);
        }

        ContentFileInfoVO file = fileLibrary.selectFileDetail(atchFileId);
        if (file == null) {
            throw new IllegalArgumentException("등록된 파일을 찾을 수 없습니다.");
        }

        ContentDetailFileInfo attachment = new ContentDetailFileInfo();
        attachment.setConSeq(conSeq);
        attachment.setDetailSeq(detailSeq);
        attachment.setAtchFileId(atchFileId);

        Integer nextOrder = contentFileDetail.selectNextFileOrderUnlessAttached(attachment);
        if (nextOrder == null) {
            return true;
        }

        attachment.setFileOrder(nextOrder.toString());
        attachment.setTimeInterval(getLibraryPlaybackTime(file));
        if (contentFileDetail.insertContentDetailFileManage(attachment) != 1) {
            throw new IllegalStateException("파일을 연결하지 못했습니다.");
        }
        if (contentDetail.updateContentDetailTimeManage(detailSeq) != 1) {
            throw new IllegalStateException("페이지 재생시간을 갱신하지 못했습니다.");
        }
        return true;
    }

    private String getLibraryPlaybackTime(ContentFileInfoVO file) {
        String playTime = file.getPlayTime();
        boolean image = "IMAGE".equals(file.getMediaType());
        if (playTime == null || playTime.isBlank()) {
            return image ? "10" : null;
        }

        BigDecimal registeredSeconds = new BigDecimal(playTime.strip());
        if (registeredSeconds.signum() < 0 || (image && registeredSeconds.signum() == 0)) {
            return image ? "10" : null;
        }
        return Integer.toString(registeredSeconds.setScale(0, RoundingMode.CEILING).intValueExact());
    }

    @Transactional(readOnly = false)
    public int insertContentDetailFileManage(ContentDetailFileInfo vo) throws Exception {
        ContentFileInfoVO file = fileLibrary.selectFileDetail(vo.getAtchFileId());
        if (file != null && "IMAGE".equals(file.getMediaType())) {
            vo.setTimeInterval(getLibraryPlaybackTime(file));
        }
        return contentFileDetail.insertContentDetailFileManage(vo);
    }

    @Transactional(readOnly = false)
	public int updateContentDetailFileManage(ContentDetailFileInfo vo)
			throws Exception {
		// TODO Auto-generated method stub
		return contentFileDetail.updateContentDetailFileManage(vo);
	}

    @Transactional(readOnly = false)
	public int deleteContentDetailFileManage(String  fileSeq)
			throws Exception {
		// TODO Auto-generated method stub
		return contentFileDetail.deleteContentDetailFileManage(fileSeq);
	}

    @Transactional(readOnly = false)
	public int updateContentOrderDetailFileManage(ContentDetailFileInfo vo)
			throws Exception {
		// TODO Auto-generated method stub
		return contentFileDetail.updateContentOrderDetailFileManage(vo);
	}

	


    @Transactional(readOnly = false)
	public int updateContentDetailFileTimeIntervalManage(
			ContentDetailFileInfo vo) throws Exception {
		// TODO Auto-generated method stub
		return contentFileDetail.updateContentDetailFileTimeIntervalManage(vo);
	}

	


	

	

}
