import { useCallback, useEffect, useState } from 'react';
import { fnAjaxFetch } from '@/service/api/fn-ajax-fetch.jsx';
import Swal from '@/lib/swal.js';
import URL from '@/constants/URL.jsx';

const PAGE_UNIT = 10;

const RESULT_LABELS = {
    PENDING: '화면 생성 완료 · 스케줄 전송 대기',
    NO_SCHEDULE: '화면 생성 완료 · 연결된 스케줄 없음',
    NO_DEVICE: '화면 생성 완료 · 전송 대상 단말기 없음',
    GENERATION_FAILED: '파일 추가 완료 · 화면 생성 실패',
    DEPENDENCY_FAILED: '연결된 다음 콘텐츠의 화면 생성 실패 · 전송 보류',
    SEND_FAILED: '화면 생성 완료 · 스케줄 전송 등록 실패',
    ATTACH_FAILED: '파일 추가 실패',
    NOT_AVAILABLE: '콘텐츠가 없거나 접근 권한이 없습니다',
    NO_PAGE: '파일을 추가할 페이지 없음',
    TIME_REQUIRED: '파일 추가 완료 · 재생시간 확인 필요',
};
const COMPLETE_STATUSES = new Set(['PENDING', 'NO_SCHEDULE']);

const ContentPickPanel = ({ atchFileId }) => {
    const [keyword, setKeyword] = useState('');
    const [list, setList] = useState([]);
    const [totalCnt, setTotalCnt] = useState(0);
    const [pageIndex, setPageIndex] = useState(1);
    const [checked, setChecked] = useState({});   // { conSeq: conNm }
    const [registering, setRegistering] = useState(false);

    const loadList = useCallback(async (page = 1, searchKeyword = '') => {
        const res = await fnAjaxFetch({
            url: URL.CON_MUTI_LIST, method: 'POST', showLoading: false,
            data: {
                searchCondition: searchKeyword ? 'conNm' : '',
                searchKeyword,
                pageIndex: String(page),
                pageUnit: String(PAGE_UNIT),
            },
        });
        setList(res?.data?.result?.resultList ?? []);
        setTotalCnt(res?.data?.result?.totalCnt ?? 0);
        setPageIndex(page);
    }, []);

    useEffect(() => {
        (async () => {
            await loadList(1, '');
        })();
    }, [loadList]);

    const handleSearch = (e) => {
        e.preventDefault();
        loadList(1, keyword);
    };

    const toggleCheck = (row) => {
        setChecked((prev) => {
            const next = { ...prev };
            if (Object.hasOwn(next, row.conSeq)) delete next[row.conSeq];
            else next[row.conSeq] = row.conNm;
            return next;
        });
    };

    const handleRegister = async () => {
        const targets = Object.entries(checked);
        if (targets.length === 0) {
            await Swal.fire({ icon: 'warning', title: '선택 필요', text: '파일을 추가할 콘텐츠를 체크해 주세요.' });
            return;
        }
        const confirm = await Swal.fire({
            icon: 'question', title: '콘텐츠에 파일 추가',
            text: `선택한 ${targets.length}개 콘텐츠의 1페이지에 파일을 추가하고 화면을 생성합니다. 연결된 스케줄이 있으면 단말기 전송을 등록합니다.`,
            showCancelButton: true, confirmButtonText: '추가', cancelButtonText: '취소',
        });
        if (!confirm.isConfirmed) return;

        setRegistering(true);
        let results;
        try {
            const res = await fnAjaxFetch({
                url: URL.CON_DETAIL_FILE_ATTACH_AND_PUBLISH, method: 'POST', showLoading: false,
                suppressErrorHandling: true,
                data: { atchFileId, conSeqs: targets.map(([conSeq]) => conSeq) },
            });
            const data = res?.data;
            results = data?.result?.resultList;
            if (data?.resultCodeInfo !== 'SUCCESS' || !Array.isArray(results)) {
                await Swal.fire({ icon: 'error', title: '처리 결과 확인 실패',
                    text: data?.resultMessage || '콘텐츠 추가 결과를 확인할 수 없습니다.' });
                return;
            }
        } catch {
            await Swal.fire({ icon: 'error', title: '처리 결과 확인 실패',
                text: '콘텐츠 추가 결과를 확인할 수 없습니다. 선택한 콘텐츠로 다시 시도해 주세요.' });
            return;
        } finally {
            setRegistering(false);
        }

        const byContent = new Map(results.map((result) => [String(result.conSeq), result]));
        const retryTargets = [];
        const resultList = document.createElement('ul');
        resultList.className = 'list-group list-group-flush text-start';
        resultList.style.maxHeight = '50vh';
        resultList.style.overflowY = 'auto';
        for (const [conSeq, conNm] of targets) {
            const { status, message } = byContent.get(conSeq) ?? {};
            const label = RESULT_LABELS[status] ?? '처리 결과를 확인할 수 없음';
            if (!COMPLETE_STATUSES.has(status)) retryTargets.push([conSeq, conNm]);

            const item = document.createElement('li');
            item.className = 'list-group-item text-break';
            const name = document.createElement('strong');
            name.textContent = conNm || conSeq;
            const outcome = document.createElement('div');
            outcome.textContent = message && message !== label ? `${label} · ${message}` : label;
            item.append(name, outcome);
            resultList.append(item);
        }
        setChecked(Object.fromEntries(retryTargets));
        await Swal.fire({
            icon: retryTargets.length ? 'warning' : 'success', title: '콘텐츠 추가 결과', html: resultList,
        });
    };

    const totalPages = Math.max(1, Math.ceil(totalCnt / PAGE_UNIT));
    const checkedCnt = Object.keys(checked).length;

    return (
        <div style={{ display: 'flex', flexDirection: 'column', height: '100%' }}>
            <h3 style={{ fontSize: 14, margin: '0 0 8px' }}>콘텐츠 검색</h3>
            <form onSubmit={handleSearch} style={{ display: 'flex', gap: 6, marginBottom: 8 }}>
                <input type="text" className="form-control" placeholder="화면명" value={keyword}
                    onChange={(e) => setKeyword(e.target.value)} />
                <button type="submit" className="btn btn-outline-dark btn-outline__gray" style={{ whiteSpace: 'nowrap' }}>검색</button>
            </form>

            <ul style={{ listStyle: 'none', padding: 0, margin: 0, flex: 1, overflowY: 'auto', maxHeight: 360,
                border: '1px solid #cbd5e1', borderRadius: 6 }}>
                {list.map((row) => (
                    <li key={row.conSeq}>
                        <label style={{ display: 'flex', alignItems: 'center', gap: 8, padding: '8px 10px', margin: 0,
                            fontSize: 13, cursor: 'pointer', borderBottom: '1px solid #e2e8f0',
                            background: Object.hasOwn(checked, row.conSeq) ? '#eff6ff' : undefined }}>
                            <input type="checkbox" checked={Object.hasOwn(checked, row.conSeq)}
                                onChange={() => toggleCheck(row)} disabled={registering} />
                            <span style={{ flex: 1, wordBreak: 'break-all' }}>{row.conNm}</span>
                            <span style={{ color: '#64748b', whiteSpace: 'nowrap', fontSize: 12 }}>{row.conScreen}</span>
                        </label>
                    </li>
                ))}
                {list.length === 0 && <li style={{ padding: 16, color: '#94a3b8', textAlign: 'center' }}>검색 결과가 없습니다.</li>}
            </ul>

            <div style={{ display: 'flex', justifyContent: 'center', alignItems: 'center', gap: 8, margin: '8px 0' }}>
                <button type="button" className="btn btn-outline-secondary btn-outline__gray btn-sm"
                    onClick={() => loadList(pageIndex - 1, keyword)} disabled={pageIndex <= 1}>‹</button>
                <span style={{ fontSize: 12, color: '#64748b' }}>{pageIndex} / {totalPages} (총 {totalCnt}건)</span>
                <button type="button" className="btn btn-outline-secondary btn-outline__gray btn-sm"
                    onClick={() => loadList(pageIndex + 1, keyword)} disabled={pageIndex >= totalPages}>›</button>
            </div>

            <button type="button" className="btn btn-primary btn-default__blue"
                onClick={handleRegister} disabled={registering || checkedCnt === 0} aria-busy={registering}>
                {registering ? '파일 추가 및 화면 반영 중…' : `체크한 콘텐츠에 추가 (${checkedCnt})`}
            </button>
        </div>
    );
};

export default ContentPickPanel;
