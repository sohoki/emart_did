package com.common.backoffice.sts.cnt.service;

import java.util.List;

import com.common.backoffice.sts.cnt.mapper.ContentMutiInfoManagerMapper;
import com.common.backoffice.sts.cnt.modals.ContentMutiInfo;
import com.common.backoffice.sts.cnt.modals.ContentMutiInfoVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;


@Transactional(readOnly = true)
@RequiredArgsConstructor
@Service
@Slf4j
public class ContentMutimanageService {


	private final ContentMutiInfoManagerMapper conMulti;

	
	public List<ContentMutiInfoVO> selectContentMutiInfoManageListByPagination(
			ContentMutiInfoVO searchVO) throws Exception {
		// TODO Auto-generated method stub
		return conMulti.selectContentMutiInfoManageListByPagination(searchVO);
	}

	public List<String> selectAccessibleContentSeqs(List<String> conSeqs, String authorCode, String groupId, String centerId) {
		if (conSeqs.isEmpty()) {
			return List.of();
		}
		return conMulti.selectAccessibleContentSeqs(conSeqs, authorCode, groupId, centerId);
	}

	
	public int selectContentMutiInfoManageListTotCnt_S(
			ContentMutiInfoVO searchVO) throws Exception {
		// TODO Auto-generated method stub
		return conMulti.selectContentMutiInfoManageListTotCnt_S(searchVO);
	}

	
	public ContentMutiInfoVO selectContentMutiInfoManageDetail(String conSeq)
			throws Exception {
		// TODO Auto-generated method stub
		return conMulti.selectContentMutiInfoManageDetail(conSeq);
	}

    public ContentMutiInfoVO selectContentMutiInfoManageView(String conSeq)
            throws Exception {
        // TODO Auto-generated method stub
        return conMulti.selectContentMutiInfoManageView(conSeq);
    }


    public List<ContentMutiInfoVO> selectDIDContentLst(
            ContentMutiInfoVO searchVO) throws Exception {
        // TODO Auto-generated method stub
        return conMulti.selectDIDContentLst(searchVO);
    }

    public String selectContentFileInfo(String conSeq) throws Exception {
        // TODO Auto-generated method stub
        return conMulti.selectContentFileInfo(conSeq);
    }


    public List<ContentMutiInfoVO> selectNextContentMutiInfo(String conSeq)
            throws Exception {
        // TODO Auto-generated method stub
        return conMulti.selectNextContentMutiInfo(conSeq);
    }


    public List<ContentMutiInfo> selectNextSeqList(String conSeq) throws Exception {
        // TODO Auto-generated method stub
        return conMulti.selectNextSeqList(conSeq) ;
    }


    public String selectMaxTimeInterval(String conSeq) throws Exception {
        // TODO Auto-generated method stub
        return conMulti.selectMaxTimeInterval(conSeq);
    }

    public String selectContentFileInfoLocal(String conSeq) throws Exception {
        // TODO Auto-generated method stub
        return conMulti.selectContentFileInfoLocal(conSeq);
    }


    public String selectMaxSeqInfo() throws Exception {
        // TODO Auto-generated method stub
        return conMulti.selectMaxSeqInfo();
    }

    @Transactional(readOnly = false)
	public int insertContentMutiInfoManage(ContentMutiInfo vo) throws Exception {
		// TODO Auto-generated method stub
		return conMulti.insertContentMutiInfoManage(vo);
	}

    @Transactional(readOnly = false)
	public int updateContentMutiInfoManage(ContentMutiInfo vo) throws Exception {
		// TODO Auto-generated method stub
		return conMulti.updateContentMutiInfoManage(vo);
	}

    @Transactional(readOnly = false)
	public int deleteContentMutiInfoManage(String conSeq) throws Exception {
		// TODO Auto-generated method stub
		return conMulti.deleteContentMutiInfoManage(conSeq);
	}

    @Transactional(rollbackFor = Exception.class)
    public void updateGeneratedContentFiles(String conSeq, String serverFile, String localFile) {
        ContentMutiInfo content = new ContentMutiInfo();
        content.setConSeq(conSeq);
        content.setConFile(serverFile);
        content.setConLocalfile(localFile);
        if (conMulti.updateContentMutiFile(content) != 1 || conMulti.updateContentMutiFileLocal(content) != 1) {
            throw new IllegalStateException("생성한 콘텐츠 HTML 파일 정보를 저장하지 못했습니다.");
        }
    }

	


	
	
}
