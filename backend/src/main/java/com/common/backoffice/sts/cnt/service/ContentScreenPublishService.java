package com.common.backoffice.sts.cnt.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

import com.common.backoffice.sts.cnt.modals.ContentDetailFileInfoVO;
import com.common.backoffice.sts.cnt.modals.ContentDetailInfo;
import com.common.backoffice.sts.cnt.modals.ContentMutiInfoVO;
import com.common.backoffice.sym.sch.service.ContentSendHistoryInfoManagerService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.sf.json.JSONArray;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class ContentScreenPublishService {

    @Value("${Common.filePath}")
    private String filePath;

    private final ContentDetailFileInfoManageService conFileinfo;
    private final ContentDetailInfoService contentDetail;
    private final ContentMutimanageService contentMuti;
    private final ContentSendHistoryInfoManagerService sendHistory;

    private final List<Object> htmlLocks = IntStream.range(0, 32).mapToObj(index -> new Object()).toList();

    // 각 콘텐츠의 생성과 전송 등록은 개별적으로 완료되어야 한다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public Map<String, String> publish(List<String> conSeqs) {
        Set<String> batchTargets = new LinkedHashSet<>(conSeqs);
        List<String> toGenerate = new ArrayList<>();
        Map<String, String> statuses = new HashMap<>();
        for (String conSeq : batchTargets) {
            String failure = getPlaybackTimeStatus(conSeq);
            if (failure == null) {
                toGenerate.add(conSeq);
            } else {
                statuses.put(conSeq, failure);
            }
        }
        publishScreens(toGenerate, batchTargets, statuses);
        return statuses;
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public Map<String, String> publishReady(List<String> conSeqs) {
        Map<String, String> statuses = new HashMap<>();
        publishScreens(conSeqs, Set.copyOf(conSeqs), statuses);
        return statuses;
    }

    private void publishScreens(List<String> toGenerate, Set<String> batchTargets, Map<String, String> statuses) {
        // 연결된 다음 콘텐츠도 이번에 생성한다면 최초 생성 파일명까지 함께 맞춘다.
        String generationDate = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE);
        Map<String, String> newHtmlDependencies = new HashMap<>();
        Set<String> generated = new LinkedHashSet<>();
        for (String conSeq : toGenerate) {
            try {
                generateContentHtml(conSeq, batchTargets, generationDate, newHtmlDependencies);
                generated.add(conSeq);
            } catch (Exception e) {
                log.error("콘텐츠 {} HTML 생성 실패", conSeq, e);
                statuses.put(conSeq, "GENERATION_FAILED");
            }
        }
        for (String conSeq : generated) {
            statuses.put(conSeq, hasFailedHtmlDependency(conSeq, newHtmlDependencies, generated)
                    ? "DEPENDENCY_FAILED"
                    : resendContent(conSeq));
        }
    }

    private boolean hasFailedHtmlDependency(String conSeq, Map<String, String> dependencies, Set<String> generated) {
        Set<String> visited = new HashSet<>();
        String nextSeq = dependencies.get(conSeq);
        while (nextSeq != null && visited.add(nextSeq)) {
            if (!generated.contains(nextSeq)) return true;
            nextSeq = dependencies.get(nextSeq);
        }
        return false;
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public String getPlaybackTimeStatus(String conSeq) {
        try {
            return conFileinfo.selectTimeIntevalNullCheck(conSeq) > 0 ? "TIME_REQUIRED" : null;
        } catch (Exception e) {
            log.error("콘텐츠 {} 재생시간 확인 실패", conSeq, e);
            return "GENERATION_FAILED";
        }
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public int resendContentSchedules(String conSeq) throws Exception {
        return sendHistory.resendContentSchedules(conSeq);
    }

    private String resendContent(String conSeq) {
        try {
            int queued = resendContentSchedules(conSeq);
            if (queued < 0) return "NO_SCHEDULE";
            if (queued == 0) return "NO_DEVICE";
            return "PENDING";
        } catch (Exception e) {
            log.error("콘텐츠 {} 스케줄 재전송 등록 실패", conSeq, e);
            return "SEND_FAILED";
        }
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public String generateContentHtml(String conSeq) throws Exception {
        return generateContentHtml(conSeq, Set.of(), LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE), Map.of());
    }

    private String generateContentHtml(String conSeq, Set<String> batchTargets, String generationDate,
                                       Map<String, String> newHtmlDependencies) throws Exception {
        // 같은 콘텐츠의 HTML을 여러 요청이 동시에 덮어쓰지 않도록 한다.
        synchronized (htmlLocks.get(Math.floorMod(conSeq.hashCode(), htmlLocks.size()))) {
            String serverHtml = renderContentHtml(conSeq, "S", batchTargets, generationDate, newHtmlDependencies);
            String localHtml = renderContentHtml(conSeq, "L", batchTargets, generationDate, newHtmlDependencies);
            Path root = Files.createDirectories(Paths.get(filePath));
            ensurePreviewAssets(root);
            String serverFile = contentHtmlFileName(contentMuti.selectContentFileInfo(conSeq),
                    defaultHtmlFileName(conSeq, "S", generationDate));
            String localFile = contentHtmlFileName(contentMuti.selectContentFileInfoLocal(conSeq),
                    defaultHtmlFileName(conSeq, "L", generationDate));

            writeContentHtml(root.resolve(serverFile), serverHtml);
            writeContentHtml(root.resolve(localFile), localHtml);
            contentMuti.updateGeneratedContentFiles(conSeq, serverFile, localFile);
            return serverFile;
        }
    }

    private String defaultHtmlFileName(String conSeq, String playGubun, String generationDate) {
        return generationDate + "_" + conSeq + ("L".equals(playGubun) ? "_local.html" : ".html");
    }

    private String contentHtmlFileName(String existing, String fallback) {
        return hasHtmlFileName(existing) ? Paths.get(existing).getFileName().toString() : fallback;
    }

    private boolean hasHtmlFileName(String fileName) {
        return fileName != null && !fileName.isBlank() && !"N".equals(fileName);
    }

    private void writeContentHtml(Path target, String html) throws IOException {
        Path temporaryFile = Files.createTempFile(target.getParent(), ".content-", ".tmp");
        try {
            Files.writeString(temporaryFile, html, StandardCharsets.UTF_8);
            try {
                Files.move(temporaryFile, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporaryFile, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporaryFile);
        }
    }

    // 생성 HTML("S")은 /upload/jquery-2.2.4.min.js, /upload/silence.mp3를 참조한다(= filePath 루트).
    // 서버마다 upload 폴더(filePath)가 달라 파일이 빠져 있으면 401/404로 화면이 안 뜨므로,
    // 없을 때만 클래스패스(resources/preview)에서 복사해 둔다.
    // (2026-11-11) 생성 HTML이 jquery-2.2.4를 참조하도록 바뀌었는데 복사 목록에 없어 리눅스 서버에서
    // jquery 401 → 화면 미표시 발생 — 2.2.4 추가. 4.0.0은 기존 생성분 호환용으로 유지.
    private void ensurePreviewAssets(Path rootPath) {
        for (String asset : new String[] { "jquery-2.2.4.min.js", "jquery-4.0.0.min.js", "silence.mp3" }) {
            Path target = rootPath.resolve(asset);
            if (Files.exists(target)) continue;
            try (java.io.InputStream in = getClass().getResourceAsStream("/preview/" + asset)) {
                if (in == null) {
                    log.warn("미리보기 리소스 누락(classpath:/preview/{})", asset);
                    continue;
                }
                Files.copy(in, target);
            } catch (Exception e) {
                log.error("미리보기 리소스 복사 실패: {} - {}", target, e.toString());
            }
        }
    }

    private String renderContentHtml(String conSeq, String playGubun, Set<String> batchTargets, String generationDate,
                                     Map<String, String> newHtmlDependencies) {
        StringBuilder htmlPage = new StringBuilder();

        try {
            ContentMutiInfoVO vo_info = contentMuti.selectContentMutiInfoManageView(conSeq);
            // 기초 정보
            String width = vo_info.getConWidth();
            String height = vo_info.getConHeight();
            String mid = vo_info.getConMid();
            String conDc = vo_info.getConDc();

            int viewType = 0;

            if (conDc == null || conDc.isEmpty() || conDc.equals("0")) {
                conDc = "1";
            }

            String width0 = "";
            String width1 = "";
            String height0 = "";
            String height1 = "";

            log.info("width : {}, height : {}, conDc : {}", width, height, conDc);

            // 변수값 설정
            int widthVal = Integer.parseInt(width);
            int heightVal = Integer.parseInt(height);
            int conDcVal = Integer.parseInt(conDc);
            int midVal = Integer.parseInt(mid);

            if (widthVal > heightVal && conDcVal > 1) {
                viewType = 1;
                width0 = mid;
                width1 = Integer.toString(widthVal - midVal);
                height0 = height;
                height1 = height;
            } else if (widthVal < heightVal && conDcVal > 1) {
                viewType = 2;
                width0 = width;
                width1 = width;
                height0 = mid;
                height1 = Integer.toString(heightVal - midVal);
            } else {
                viewType = 0;
                width0 = width;
                height0 = height;
                width1 = width;
                height1 = height;
            }

            /**
             * 콘텐츠 화면 생성 부 !
             */
            htmlPage.append("<!DOCTYPE HTML>\r\n");
            htmlPage.append("<html>\r\n");
            htmlPage.append("<head>\r\n");
            htmlPage.append("<meta http-equiv='Content-Type' content='text/html; charset=utf-8'>\r\n");
            htmlPage.append("<meta name='viewport' content='width=device-width, initial-scale=1.0'>\r\n");
            htmlPage.append("<title>").append(vo_info.getConNm()).append("</title>\r\n");

            // jquery-4.0.0.min.js를 upload 루트(webapp/upload/jquery-4.0.0.min.js, "/upload/**"로
            // 정적 서빙됨 — WebMvcConfig 참고)에 배치해 둠. "L"(로컬) 재생은 단말기에 HTML과 같이
            // 내려받아 저장해 두는 방식이라 상대경로(./)로 참조하고, "S"(서버) 재생은 서버에서
            // 바로 내려주므로 절대경로(/upload/)로 참조한다.
            /*
            if ("L".equals(playGubun)) {
                htmlPage.append("<script type='text/javascript' src='./jquery-4.0.0.min.js'></script>\r\n");
            } else {
                htmlPage.append("<script type='text/javascript' src='/upload/jquery-4.0.0.min.js'></script>\r\n");
            }
             */
            if ("L".equals(playGubun)) {
                htmlPage.append("<script type='text/javascript' src='./jquery-2.2.4.min.js'></script>\r\n");
            } else {
                htmlPage.append("<script type='text/javascript' src='/upload/jquery-2.2.4.min.js'></script>\r\n");
            }

            List<ContentDetailInfo> detailInfo = contentDetail.selectContentDetailLst(conSeq);

            htmlPage.append("<script type='text/javascript'>\r\n");

            for (int i = 0; i < detailInfo.size(); i++) {
                ContentDetailFileInfoVO searchVO = new ContentDetailFileInfoVO();
                searchVO.setConSeq(conSeq);
                searchVO.setDetailSeq(detailInfo.get(i).getDetailSeq());
                List<ContentDetailFileInfoVO> detailFileContent = conFileinfo.selectContentDetailFileLst(searchVO);
                JSONArray jsonA = JSONArray.fromObject(detailFileContent);

                if (i == 0 && !detailFileContent.isEmpty()) {
                    System.out.println(detailFileContent.get(0).getAtchFileId());
                    System.out.println(detailFileContent.get(0).getMediaType());
                }
                htmlPage.append("    var albumLst").append(i).append(" = '").append(jsonA).append("';\r\n");
                htmlPage.append("    var contentCount").append(i).append(" = 0;\r\n");
                htmlPage.append("    var jsonData").append(i).append(";\r\n");
                htmlPage.append("    var firstPlay").append(i).append(", errorFlag").append(i).append(";\r\n");
                htmlPage.append("    var prepareFileNm").append(i).append(", prepareFileType").append(i)
                        .append(", prepareFileTime").append(i).append(", prepareFileStreCours").append(i)
                        .append(", prepareMakeType").append(i).append(";\r\n");
            }

            // onRead
            htmlPage.append("    $(document).ready(function(){\r\n");
            htmlPage.append("        console.log('contents play start');\r\n");
            htmlPage.append("        function startContentSch(){\r\n");
            for (int i = 0; i < detailInfo.size(); i++) {
                htmlPage.append("            jsonData").append(i).append(" = JSON.parse(albumLst").append(i).append(");\r\n");
                htmlPage.append("            if(jsonData").append(i).append(".length > 0){\r\n");
                htmlPage.append("                firstPlay").append(i).append(" = true;\r\n");
                htmlPage.append("                tagMaking").append(i)
                        .append("(jsonData").append(i).append("[contentCount").append(i).append("].streFileNm, ")
                        .append("jsonData").append(i).append("[contentCount").append(i).append("].mediaType, ")
                        .append("jsonData").append(i).append("[contentCount").append(i).append("].timeInterval, ")
                        .append("jsonData").append(i).append("[contentCount").append(i).append("].fileStreCours, 'A');\r\n");
                htmlPage.append("            }\r\n");
            }
            htmlPage.append("        }\r\n");
            htmlPage.append("        startContentSch();\r\n");
            htmlPage.append("    });\r\n");

            for (int i = 0; i < detailInfo.size(); i++) {
                htmlPage.append("    function tagMaking").append(i).append("(fileNm, fileType, fileInterval, fileStreCours, makeType){\r\n");
                htmlPage.append("        var result, mediaTag;\r\n");

                if ("L".equals(playGubun)) {
                    htmlPage.append("        if (makeType == 'A'){\r\n");
                    htmlPage.append("            $('#content_show").append(i).append("a').html('');\r\n");
                    htmlPage.append("            switch(fileType){\r\n");
                    if (i == 0) {
                        htmlPage.append("                case 'IMAGE' : result = '<img id=\"content").append(i).append("a\" src=\"./'+fileNm+'\" width=\"").append(width0).append("\" height=\"").append(height0).append("\" />'; break;\r\n");
                    } else {
                        htmlPage.append("                case 'IMAGE' : result = '<img id=\"content").append(i).append("a\" src=\"./'+fileNm+'\" width=\"").append(width1).append("\" height=\"").append(height1).append("\" />'; break;\r\n");
                    }
                    htmlPage.append("                case 'MEDIA' : result = '<video id=\"content").append(i).append("a\" src=\"./'+fileNm+'\"><source type=\"video/mp4\"/></video>'; break;\r\n");
                    htmlPage.append("                default      : result = '<audio id=\"content").append(i).append("a\" controls src=\"./'+fileNm+'\"><source type=\"audio/mpeg\"/></audio>'; break;\r\n");
                    htmlPage.append("            }\r\n");
                    htmlPage.append("            mediaTag = $('#content").append(i).append("a');\r\n");
                    htmlPage.append("            $('#content_show").append(i).append("a').html(result);\r\n");
                    htmlPage.append("        } else {\r\n");
                    htmlPage.append("            $('#content_show").append(i).append("b').html('');\r\n");
                    htmlPage.append("            switch(fileType){\r\n");
                    if (i == 0) {
                        htmlPage.append("                case 'IMAGE' : result = '<img id=\"content").append(i).append("b\" src=\"./'+fileNm+'\" width=\"").append(width0).append("\" height=\"").append(height0).append("\" />'; break;\r\n");
                    } else {
                        htmlPage.append("                case 'IMAGE' : result = '<img id=\"content").append(i).append("b\" src=\"./'+fileNm+'\" width=\"").append(width1).append("\" height=\"").append(height1).append("\" />'; break;\r\n");
                    }
                    htmlPage.append("                case 'MEDIA' : result = '<video id=\"content").append(i).append("b\" src=\"./'+fileNm+'\"><source type=\"video/mp4\"/></video>'; break;\r\n");
                    htmlPage.append("                default      : result = '<audio id=\"content").append(i).append("b\" controls src=\"./'+fileNm+'\"><source type=\"audio/mpeg\"/></audio>'; break;\r\n");
                    htmlPage.append("            }\r\n");
                    htmlPage.append("            mediaTag = $('#content").append(i).append("b');\r\n");
                    htmlPage.append("            $('#content_show").append(i).append("b').html(result);\r\n");
                    htmlPage.append("        }\r\n");
                } else {
                    htmlPage.append("        if (makeType == 'A'){\r\n");
                    htmlPage.append("            $('#content_show").append(i).append("a').html('');\r\n");
                    htmlPage.append("            switch(fileType){\r\n");
                    if (i == 0) {
                        htmlPage.append("                case 'IMAGE' : result = '<img id=\"content").append(i).append("a\" src=\"/upload'+fileStreCours+fileNm+'\" width=\"").append(width0).append("\" height=\"").append(height0).append("\" />'; break;\r\n");
                    } else {
                        htmlPage.append("                case 'IMAGE' : result = '<img id=\"content").append(i).append("a\" src=\"/upload'+fileStreCours+fileNm+'\" width=\"").append(width1).append("\" height=\"").append(height1).append("\" />'; break;\r\n");
                    }
                    htmlPage.append("                case 'MEDIA' : result = '<video id=\"content").append(i).append("a\" src=\"/upload'+fileStreCours+fileNm+'\"><source type=\"video/mp4\"/></video>'; break;\r\n");
                    htmlPage.append("                default      : result = '<audio id=\"content").append(i).append("a\" controls src=\"/upload'+fileStreCours+fileNm+'\"><source type=\"audio/mpeg\"/></audio>'; break;\r\n");
                    htmlPage.append("            }\r\n");
                    htmlPage.append("            mediaTag = $('#content").append(i).append("a');\r\n");
                    htmlPage.append("            $('#content_show").append(i).append("a').html(result);\r\n");
                    htmlPage.append("        } else {\r\n");
                    htmlPage.append("            $('#content_show").append(i).append("b').html('');\r\n");
                    htmlPage.append("            switch(fileType){\r\n");
                    if (i == 0) {
                        htmlPage.append("                case 'IMAGE' : result = '<img id=\"content").append(i).append("b\" src=\"/upload'+fileStreCours+fileNm+'\" width=\"").append(width0).append("\" height=\"").append(height0).append("\" />'; break;\r\n");
                    } else {
                        htmlPage.append("                case 'IMAGE' : result = '<img id=\"content").append(i).append("b\" src=\"/upload'+fileStreCours+fileNm+'\" width=\"").append(width1).append("\" height=\"").append(height1).append("\" />'; break;\r\n");
                    }
                    htmlPage.append("                case 'MEDIA' : result = '<video id=\"content").append(i).append("b\" src=\"/upload'+fileStreCours+fileNm+'\"><source type=\"video/mp4\"/></video>'; break;\r\n");
                    htmlPage.append("                default      : result = '<audio id=\"content").append(i).append("b\" controls src=\"/upload'+fileStreCours+fileNm+'\"><source type=\"audio/mpeg\"/></audio>'; break;\r\n");
                    htmlPage.append("            }\r\n");
                    htmlPage.append("            mediaTag = $('#content").append(i).append("b');\r\n");
                    htmlPage.append("            $('#content_show").append(i).append("b').html(result);\r\n");
                    htmlPage.append("        }\r\n");
                }
                htmlPage.append("        if(firstPlay").append(i).append("){\r\n");
                htmlPage.append("            firstPlay").append(i).append(" = false;\r\n");
                htmlPage.append("            mediaPlaySetting").append(i).append("(fileNm, fileType, fileInterval, fileStreCours, makeType);\r\n");
                htmlPage.append("        } else if (errorFlag").append(i).append("){\r\n");
                htmlPage.append("            errorFlag").append(i).append(" = false;\r\n");
                htmlPage.append("            mediaPlaySetting").append(i).append("(fileNm, fileType, fileInterval, fileStreCours, makeType);\r\n");
                htmlPage.append("        } else {\r\n");
                htmlPage.append("            prepareFileNm").append(i).append(" = fileNm;\r\n");
                htmlPage.append("            prepareFileType").append(i).append(" = fileType;\r\n");
                htmlPage.append("            prepareFileTime").append(i).append(" = fileInterval;\r\n");
                htmlPage.append("            prepareFileStreCours").append(i).append(" = fileStreCours;\r\n");
                htmlPage.append("            prepareMakeType").append(i).append(" = makeType;\r\n");
                htmlPage.append("        }\r\n");
                htmlPage.append("    }\r\n");
            }

            for (int i = 0; i < detailInfo.size(); i++) {
                htmlPage.append("    function mediaPlaySetting").append(i).append("(fileNm, fileType, fileInterval, fileStreCours, makeType){\r\n");
                htmlPage.append("        var mediaTag;\r\n");
                htmlPage.append("        var contentLoadCheck = setTimeout(function(){\r\n");
                htmlPage.append("            console.log('CONTENTS LOADING ISSUE, NEXT !');\r\n");
                htmlPage.append("            nextSeqConChk").append(i).append("('1', makeTypeRevers(makeType));\r\n");
                htmlPage.append("        }, 3000);\r\n");
                htmlPage.append("        var contentPauseChk = setTimeout(function(){\r\n");
                htmlPage.append("            console.log('content Pause ? Play Time : ' + ((fileInterval*1000)+3000));\r\n");
                htmlPage.append("            nextSeqConChk").append(i).append("('2', prepareMakeType").append(i).append(");\r\n");
                htmlPage.append("        }, ((fileInterval*1000)+3000));\r\n");
                htmlPage.append("        switch(makeType){\r\n");
                htmlPage.append("            case 'A' : mediaTag = $('#content").append(i).append("a'); $('#content_show").append(i).append("b').css('z-index', '150'); break;\r\n");
                htmlPage.append("            case 'B' : mediaTag = $('#content").append(i).append("b'); $('#content_show").append(i).append("b').css('z-index', '300'); break;\r\n");
                htmlPage.append("        }\r\n");
                htmlPage.append("        if(fileType == 'IMAGE'){\r\n");
                htmlPage.append("            mediaTag.each(function(){\r\n");
                htmlPage.append("                clearTimeout(contentLoadCheck);\r\n");
                htmlPage.append("                setTimeout(function(){\r\n");
                htmlPage.append("                    clearTimeout(contentPauseChk);\r\n");
                htmlPage.append("                    nextSeqConChk").append(i).append("('2', prepareMakeType").append(i).append(");\r\n");
                htmlPage.append("                }, fileInterval*1000);\r\n");
                htmlPage.append("                nextSeqConChk").append(i).append("('1', makeTypeRevers(makeType));\r\n");
                htmlPage.append("            });\r\n");
                htmlPage.append("        } else {\r\n");
                htmlPage.append("            mediaTag[0].autoplay = true;\r\n");
                if ("L".equals(playGubun)) {
                    htmlPage.append("            mediaTag[0].src = './' + fileNm + '?autoplay=1';\r\n");
                } else {
                    htmlPage.append("            mediaTag[0].src = '/upload' + fileStreCours+fileNm + '?autoplay=1';\r\n");
                }
                // 브라우저(크롬 등)는 소리 있는 자동재생을 막아서 동영상이 첫 프레임에서 멈춘다 —
                // 재생이 거부되면 음소거 후 다시 재생
                htmlPage.append("            var playPromise = mediaTag[0].play();\r\n");
                htmlPage.append("            if (playPromise && playPromise.catch) {\r\n");
                htmlPage.append("                playPromise.catch(function(){ mediaTag[0].muted = true; mediaTag[0].play(); });\r\n");
                htmlPage.append("            }\r\n");
                htmlPage.append("            mediaTag.on('loadeddata', function(){\r\n");
                htmlPage.append("                clearTimeout(contentLoadCheck);\r\n");
                htmlPage.append("                nextSeqConChk").append(i).append("('1', makeTypeRevers(makeType));\r\n");
                htmlPage.append("            });\r\n");
                htmlPage.append("            mediaTag.on('ended', function(){\r\n");
                htmlPage.append("                clearTimeout(contentPauseChk);\r\n");
                htmlPage.append("                nextSeqConChk").append(i).append("('2', prepareMakeType").append(i).append(");\r\n");
                htmlPage.append("            });\r\n");
                htmlPage.append("        }\r\n");
                htmlPage.append("        mediaTag.on('error', function(err){\r\n");
                htmlPage.append("            clearTimeout(contentLoadCheck);\r\n");
                htmlPage.append("            clearTimeout(contentPauseChk);\r\n");
                htmlPage.append("            console.log('CONTENT NAME : ' + fileNm + ', ERROR !');\r\n");
                htmlPage.append("            errorFlag").append(i).append(" = true;\r\n");
                htmlPage.append("            nextSeqConChk").append(i).append("('1', makeType);\r\n");
                htmlPage.append("        });\r\n");
                htmlPage.append("    }\r\n");

                htmlPage.append("    function nextSeqConChk").append(i).append("(checkType, makeType){\r\n");
                htmlPage.append("        if(contentCount").append(i).append(" == jsonData").append(i).append(".length){\r\n");
                htmlPage.append("            location.href = document.location.href;\r\n");
                htmlPage.append("        } else {\r\n");
                htmlPage.append("            if(checkType == '1'){\r\n");
                htmlPage.append("                contentCount").append(i).append("++;\r\n");
                htmlPage.append("                if(contentCount").append(i).append(" != jsonData").append(i).append(".length){\r\n");
                htmlPage.append("                    tagMaking").append(i)
                        .append("(jsonData").append(i).append("[contentCount").append(i).append("].streFileNm, ")
                        .append("jsonData").append(i).append("[contentCount").append(i).append("].mediaType, ")
                        .append("jsonData").append(i).append("[contentCount").append(i).append("].timeInterval, ")
                        .append("jsonData").append(i).append("[contentCount").append(i).append("].fileStreCours, makeType);\r\n");
                htmlPage.append("                }\r\n");
                htmlPage.append("            } else {\r\n");
                htmlPage.append("                mediaPlaySetting").append(i)
                        .append("(prepareFileNm").append(i).append(", prepareFileType").append(i)
                        .append(", prepareFileTime").append(i).append(", prepareFileStreCours").append(i)
                        .append(", prepareMakeType").append(i).append(");\r\n");
                htmlPage.append("            }\r\n");
                htmlPage.append("        }\r\n");
                htmlPage.append("    }\r\n");
            }

            htmlPage.append("    function makeTypeRevers(makeType){\r\n");
            htmlPage.append("        if(makeType == 'A'){\r\n");
            htmlPage.append("            return 'B';\r\n");
            htmlPage.append("        } else {\r\n");
            htmlPage.append("            return 'A';\r\n");
            htmlPage.append("        }\r\n");
            htmlPage.append("    }\r\n");
            htmlPage.append("</script>\r\n");

            String nextSeq = vo_info.getConNextSeq();
            if (nextSeq != null && !nextSeq.isEmpty() && !"0".equals(nextSeq)) {
                htmlPage.append("<script type='text/javascript'> \r\n");
                String pageUrl = "";
                if ("L".equals(playGubun)) {
                    pageUrl = contentMuti.selectContentFileInfoLocal(nextSeq);
                } else {
                    pageUrl = contentMuti.selectContentFileInfo(nextSeq);
                }
                if (batchTargets.contains(nextSeq)) {
                    newHtmlDependencies.put(conSeq, nextSeq);
                    if (!hasHtmlFileName(pageUrl)) {
                        pageUrl = defaultHtmlFileName(nextSeq, playGubun, generationDate);
                    }
                }
                String pageTime = contentMuti.selectMaxTimeInterval(nextSeq);
                int timeoutSec = (pageTime != null && !pageTime.isEmpty()) ? Integer.parseInt(pageTime) * 1000 : 0;

                htmlPage.append("setTimeout('nextPage()', ").append(timeoutSec).append(");\r\n");
                htmlPage.append("function nextPage(){\r\n");
                htmlPage.append("    location.href='").append(pageUrl).append("';\r\n");
                htmlPage.append("}\r\n");
                htmlPage.append("</script>\r\n");
            }

            htmlPage.append("<style>\r\n");
            htmlPage.append("    body{\r\n");
            htmlPage.append("        margin : 0;\r\n");
            htmlPage.append("        background-color : #000;\r\n");
            htmlPage.append("    }\r\n");

            for (int i = 0; i < detailInfo.size(); i++) {
                htmlPage.append("    .contentBox").append(i).append("{\r\n");
                htmlPage.append("        position : fixed;\r\n");
                htmlPage.append("        top : 0;\r\n");
                if (i == 0) {
                    htmlPage.append("        width: ").append(width0).append("px; height: ").append(height0).append("px;\r\n");
                } else {
                    htmlPage.append("        width: ").append(width1).append("px; height: ").append(height1).append("px;\r\n");
                    if (viewType == 1) {
                        htmlPage.append("        left: ").append(mid).append("px;\r\n");
                    } else if (viewType == 2) {
                        htmlPage.append("        top: ").append(mid).append("px;\r\n");
                    }
                }
                htmlPage.append("        float : left;\r\n");
                htmlPage.append("        background-color : #000;\r\n");
                htmlPage.append("    }\r\n");

                htmlPage.append("    .contentBox").append(i).append(" video{\r\n");
                if (viewType == 0) {
                    htmlPage.append("        width: ").append(width0).append("px; height: ").append(height0).append("px;\r\n");
                    htmlPage.append("        min-width: ").append(width0).append("px; min-height: ").append(height0).append("px;\r\n");
                } else {
                    if (i == 0) {
                        htmlPage.append("        width: ").append(width0).append("px; height: ").append(height0).append("px;\r\n");
                        htmlPage.append("        min-width: ").append(width0).append("px; min-height: ").append(height0).append("px;\r\n");
                    } else {
                        htmlPage.append("        width: ").append(width1).append("px; height: ").append(height1).append("px;\r\n");
                        htmlPage.append("        min-width: ").append(width1).append("px; min-height: ").append(height1).append("px;\r\n");
                    }
                    htmlPage.append("        object-fit: fill;\r\n");
                }
                htmlPage.append("    }\r\n");
            }

            htmlPage.append("</style>\r\n");
            htmlPage.append("</head>\r\n");
            htmlPage.append("<body>\r\n");

            if ("L".equals(playGubun)) {
                htmlPage.append("    <iframe src='./silence.mp3' allow='autoplay' id='setAudio' style='display:none'></iframe>\r\n");
            } else {
                htmlPage.append("    <iframe src='/upload/silence.mp3' allow='autoplay' id='setAudio' style='display:none'></iframe>\r\n");
            }

            for (int i = 0; i < detailInfo.size(); i++) {
                htmlPage.append("    <div id='content_show").append(i).append("a' class='contentBox").append(i).append("' style='z-index:200;'></div>\r\n");
                htmlPage.append("    <div id='content_show").append(i).append("b' class='contentBox").append(i).append("' style='z-index:150;'></div>\r\n");
            }
            htmlPage.append("</body>\r\n");
            htmlPage.append("</html>\r\n");

        } catch (Exception e) {
            throw new IllegalStateException("콘텐츠 " + conSeq + " HTML 렌더링에 실패했습니다.", e);
        }

        return htmlPage.toString();
    }
}
