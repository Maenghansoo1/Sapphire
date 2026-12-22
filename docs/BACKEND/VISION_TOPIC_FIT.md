# 사진-주제 적합도 판정 (B10)

`PHOTO_NOW`(지금 이 순간)·`PHOTO_COLOR`(색깔 사냥) 제출이 커밋되면 `SubmissionCreatedEvent` 가 발생한다.
커밋 뒤 `visionExecutor` 가 판정을 실행한다: 저장된 이미지를 읽고, 미션의 `subject`(주제) 또는 `color`(색)를 읽어
비전 서비스의 `POST /v1/topic-fit` 을 부르고, 돌아온 적합도(`fit`)를 판정해 `submission_ai_reviews` 에 기록한다.
제출 요청은 판정을 기다리지 않는다. 비전 서비스 계약은 [`ml/vision-service/README.md`](../../ml/vision-service/README.md) 에 있다.

비전 서비스는 이미지·틀·주제를 받는다. 이미지는 설정된 우리 비전 서비스(`hawe.vision.base-url`)에만 가고, 미션 문장 AI 에는 보내지 않는다.
원점수는 DB 의 `fit_score` 에만 둔다. 판정이 `DONE` 이 되면 AI 마스코트 "별이"가 그 판정을 댓글로 단다:
`aiDetail: {"kind":"PHOTO_SCORE","score":73}`. 피드·상세 응답에는 `aiReview` 필드가 없다(2026-10-20 별이 댓글로 대체).

표시 점수는 `fit` 을 0~100 으로 바꾼 값이다: `fit` 0 → 0, `good` 기준 → 60, `perfect` 기준 → 80, 0.5 이상 → 100, 그 사이는 선형 보간.
꺼져 있거나, 대기 중이거나, 실패했거나, 건너뛴 판정은 점수 댓글을 만들지 않는다.
별이는 비전 서비스와 상관없이 지원하는 사진 제출에 무작위 반응을 하나 단다.

## 판정 기준

| 틀 | 찰떡(Perfect) 배지 | 칭찬(Good) 댓글 |
| --- | ---: | ---: |
| `PHOTO_NOW` | 0.024 | 0.017 |
| `PHOTO_COLOR` | 0.132 | 0.104 |

- 기준값은 2026-10-13, 사진 177장으로 한 [평가](../../ml/vision-service/EVAL.md) 결과다. 각 경계는 `>=` 로 비교한다.
- Perfect 이상이면 `PERFECT_FIT` 과 칭찬 댓글, Good 이상이면 칭찬 댓글, 그보다 낮으면 배지 없이 격려 댓글이다.
- 댓글 문구는 3가지 중 제출 ID 로 고정적으로 고른다. 부정적인 평가나 이모지는 쓰지 않는다.
- 도장(참잘했어요·지각·벌점)은 제출 여부만으로 정해지며 이 점수와 무관하다.

## 설정

| 속성 | 기본값 |
| --- | --- |
| `hawe.vision.enabled` | `false` (`HAWE_VISION_ENABLED`) |
| `hawe.vision.base-url` | `http://localhost:8001` (`HAWE_VISION_BASE_URL`) |
| `hawe.vision.connect-timeout` | `3s` |
| `hawe.vision.read-timeout` | `10s` (`HAWE_VISION_READ_TIMEOUT`) |
| `hawe.vision.retry-delay` | `2s` |
| `hawe.vision.photo-now.perfect-threshold` / `good-threshold` | `0.024` / `0.017` |
| `hawe.vision.photo-color.perfect-threshold` / `good-threshold` | `0.132` / `0.104` |
| `hawe.vision.api-key` | empty (`HAWE_VISION_API_KEY`) |
| `hawe.vision.send-image-key` | `false` (`HAWE_VISION_SEND_IMAGE_KEY`) |
| `hawe.vision.lambda-function` | empty (`HAWE_VISION_LAMBDA_FUNCTION`) |
| `hawe.vision.lambda-region` | `ap-northeast-2` (`HAWE_VISION_LAMBDA_REGION`) |

When `lambda-function` is set, the backend skips HTTP and invokes that Lambda with the AWS SDK, using the
server's IAM role (the EC2 instance role). The payload is `{"imageKey","topic","template"}` JSON, so the image
always travels as its S3 key. Lambda Web Adapter forwards this non-HTTP event to the vision service's
`POST /events`. A function error or an error body (`code`) counts as a failed attempt, the same as an HTTP error.

When `api-key` is set, requests carry it in the `X-Hawe-Vision-Key` header. When `send-image-key` is
`true`, the backend sends the stored S3 key (`imageKey`) instead of the image bytes, and the vision
service reads the object from its own `HAWE_VISION_S3_BUCKET`. Use this only with S3 storage and the
Lambda deployment (`ml/vision-service/Dockerfile.lambda`): Lambda Function URLs cap request bodies at
6MB while photos may be up to 10MB. Raise `read-timeout` to about `30s` there, because the first call
after an idle period loads the models.

## 실패·중복 처리

- 꺼져 있으면 리스너가 바로 끝나므로 판정 행도, 비전 서비스 요청도 생기지 않는다.
- 판정은 `INSERT IGNORE` 로 행 하나를 차지한다. 같은 이벤트가 두 번 와도 다시 실행하지 않는다.
- 미션 주제가 잘못됐으면 `SKIPPED`. 이미지·서비스 오류는 한 번 다시 시도한 뒤 `FAILED`. 어느 쪽도 제출·피드를 막지 않는다.
- 실행기 큐가 가득 차면 로그만 남기고 작업을 버린다. 자동 재처리는 없다.
- 비전 서비스 호출은 HTTP/1.1 로 고정한다(uvicorn 이 h2c 업그레이드 요청을 400 으로 거절하던 문제, `docs/TEST/문제점_해결.md`).
- 그룹 삭제·회원 탈퇴 때는 제출물보다 판정 행을 먼저 지운다.

## 한계

- 기준값을 바꿔도 이미 끝난 판정은 다시 계산하지 않는다.
- 색 모델은 일상 주제 모델보다 덜 정확해서 기준값을 틀별로 따로 둔다.
- 그룹 삭제가 판정 행을 지운 뒤 제출물을 지우기 전 사이에 판정 작업이 새 대기 행을 넣는 아주 좁은 경쟁 상태가 남아 있다. 삭제와 판정이 동시에 일어나야 생기며 이번 범위에서 해결하지 않았다.
