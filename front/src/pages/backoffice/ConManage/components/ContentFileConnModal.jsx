import { useNavigate } from 'react-router-dom';
import '@/style/Modal.css';

const ContentFileConnModal = ({ open, fileName, connList = [], onClose, onDelete, deleting = false }) => {
    const navigate = useNavigate();

    if (!open) return null;

    const handleMove = (conSeq) => {
        onClose?.();
        navigate(`/backoffice/sub/conManage/muti/edit?conSeq=${conSeq}`);
    };

    return (
        <>
            <div className="modal-backdrop-custom" onClick={deleting ? undefined : onClose} />
            <div className="modal-custom">
                <div className="modal-dialog modal-dialog-centered modal-dialog-scrollable"
                    style={{ width: 520, maxWidth: '90%', backgroundColor: 'var(--bs-body-bg, #fff)' }}>
                    <div className="modal-content">
                        <div className="modal-header">
                            <div className="modal-title">
                                <h2 className="modal-title__title">{onDelete ? '사용 중인 콘텐츠' : '삭제 불가 — 사용 중인 콘텐츠'}</h2>
                            </div>
                            <button type="button" className="modal-close" aria-label="닫기" onClick={onClose} disabled={deleting} />
                        </div>

                        <div className="modal-body tab-content">
                            <div className="modal-body__content tab-pane show active">
                                <div style={{ marginBottom: 10, fontSize: 13, color: '#334155' }}>
                                    <b>{fileName}</b> 파일이 아래 {connList.length}개 콘텐츠에서 사용 중입니다.<br />
                                    {onDelete
                                        ? '삭제하면 모든 편성에서 파일을 제거하고 화면을 다시 생성해 연결된 스케줄의 전송을 등록합니다.'
                                        : '콘텐츠를 클릭하면 편성 화면으로 이동합니다. 파일을 제외한 뒤 다시 삭제해 주세요.'}
                                </div>
                                <ul style={{ listStyle: 'none', padding: 0, margin: 0, maxHeight: 360, overflowY: 'auto' }}>
                                    {connList.map((c) => (
                                        <li key={c.conSeq}>
                                            <button type="button" onClick={() => handleMove(c.conSeq)} disabled={deleting}
                                                style={{
                                                    width: '100%', display: 'flex', justifyContent: 'space-between', alignItems: 'center',
                                                    padding: '10px 12px', marginBottom: 6, fontSize: 13, textAlign: 'left',
                                                    border: '1px solid #cbd5e1', borderRadius: 6, background: '#fff', cursor: 'pointer',
                                                }}>
                                                <span>{c.conNm}</span>
                                                <span style={{ color: '#64748b', whiteSpace: 'nowrap' }}>
                                                    {c.connCount}건 배치 ›
                                                </span>
                                            </button>
                                        </li>
                                    ))}
                                </ul>
                            </div>
                        </div>

                        <div className="modal-footer">
                            <div className="modal-footer__right">
                                <button type="button" className="btn btn-action__lightblue" onClick={onClose} disabled={deleting}>닫기</button>
                                {onDelete && (
                                    <button type="button" className="btn btn-danger" onClick={onDelete}
                                        disabled={deleting} aria-busy={deleting}>
                                        {deleting ? '삭제 처리 중…' : '삭제'}
                                    </button>
                                )}
                            </div>
                        </div>
                    </div>
                </div>
            </div>
        </>
    );
};

export default ContentFileConnModal;
