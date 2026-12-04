"""시연 전 데이터 초기화(S10-2).

실행:  python scripts/demo_reset.py                 지울 건수만 보여 준다(아무것도 안 바꾼다)
       python scripts/demo_reset.py --yes           실제로 지운다. 되돌릴 수 없다
옵션:  --container 이름   기본 ai-assistant-db-1
       --drop-cache       모델·OCR 응답 캐시도 지운다(기본은 남김: 같은 파일을 다시 올리면 호출 없이 처리)

남기는 것: Gmail·캘린더 연결, 자율 단계, 모델 모드. 동기화 위치는 지워서 다음 동기화 때 처음부터 다시 가져온다.
앱에서만 지우며 구글 캘린더·Gmail의 내용은 건드리지 않는다(그래서 동기화하면 다시 들어온다).
업로드한 원본 파일 폴더는 지우지 않는다. DB 접속 정보는 컨테이너 안의 환경 변수를 쓰며 출력하지 않는다.
"""
import argparse
import subprocess
import sys

DATA = ["documents", "tasks", "events", "entities", "entity_aliases", "document_entities", "receipts",
        "approval_items", "action_log", "chunks", "agent_plans", "calendar_writes", "alerts", "briefings",
        "style_rules", "llm_logs"]
CACHE = ["llm_cache", "ocr_cache"]


def psql(container, sql):
    result = subprocess.run(
        ["docker", "exec", "-i", container, "sh", "-c",
         'psql -v ON_ERROR_STOP=1 -At -U "$POSTGRES_USER" -d "$POSTGRES_DB"'],
        input=sql, capture_output=True, text=True, encoding="utf-8")
    if result.returncode:
        sys.exit("DB 명령이 실패했습니다: " + result.stderr.strip())
    return result.stdout.strip()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--yes", action="store_true")
    parser.add_argument("--drop-cache", action="store_true")
    parser.add_argument("--container", default="ai-assistant-db-1")
    args = parser.parse_args()

    tables = DATA + (CACHE if args.drop_cache else [])
    counts = psql(args.container, " UNION ALL ".join(f"SELECT '{t}', count(*) FROM {t}" for t in tables) + ";")
    print("지울 행 수:")
    print(counts.replace("|", ": "))
    if not args.yes:
        print("\n아무것도 지우지 않았습니다. 지우려면 --yes를 붙이세요.")
        return
    # CASCADE를 쓰지 않는다. 목록에 없는 표가 걸려 있으면 지우지 않고 실패한다.
    psql(args.container,
         "BEGIN;\n"
         f"TRUNCATE {', '.join(tables)} RESTART IDENTITY;\n"
         "UPDATE gmail_account SET last_sync_at = NULL, error = NULL;\n"
         "UPDATE calendar_account SET sync_token = NULL, last_sync_at = NULL, error = NULL;\n"
         "COMMIT;")
    print("\n지웠습니다.")


if __name__ == "__main__":
    main()
