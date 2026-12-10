package com.project.assistant.input;

import java.io.IOException;
import java.time.format.DateTimeFormatter;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

import com.project.assistant.document.FileType;

/** 올린 파일(.eml, 카톡 txt, 이미지, PDF, CSV)을 읽는다. 종류는 확장자로 이미 정해져 있다. */
@Component
public class UploadAdapter implements InputAdapter {

	private static final DateTimeFormatter HEADER_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm xxx");

	@Override
	public String source(FileType fileType) {
		return switch (fileType) {
			case KAKAO_TXT -> "kakao_txt";
			case SLACK_MSG -> "slack";
			case CHAT_MSG -> "messenger";
			default -> "upload";
		};
	}

	@Override
	public ParsedInput read(InputFile file) throws InputReadException {
		return switch (file.type()) {
			case EML -> readEml(file);
			case KAKAO_TXT -> readKakao(file);
			case CSV -> readCsv(file);
			case PDF -> readPdf(file);
			case IMAGE -> readImage(file);
			case SLACK_MSG -> readSlack(file);
			case CHAT_MSG -> readChat(file);
		};
	}

	private ParsedInput readEml(InputFile file) throws InputReadException {
		EmlParser.Result mail = EmlParser.parse(file.content());
		StringBuilder raw = new StringBuilder();
		appendHeader(raw, "보낸 사람", mail.from());
		appendHeader(raw, "받는 사람", mail.to());
		appendHeader(raw, "제목", mail.subject());
		appendHeader(raw, "날짜", mail.date() == null ? null : mail.date().format(HEADER_DATE));
		raw.append('\n').append(mail.body());
		String title = mail.subject() == null || mail.subject().isBlank() ? file.filename() : mail.subject();
		return new ParsedInput(title, mail.from(), mail.date(), TextDecoder.clean(raw.toString()));
	}

	private static void appendHeader(StringBuilder sb, String name, String value) {
		if (value != null && !value.isBlank()) {
			sb.append(name).append(": ").append(value).append('\n');
		}
	}

	private ParsedInput readKakao(InputFile file) throws InputReadException {
		String text = TextDecoder.decode(file.content());
		KakaoTxtParser.Result chat = KakaoTxtParser.parse(text);
		return new ParsedInput(file.filename(), chat.room(), chat.lastMessageAt(), TextDecoder.clean(text));
	}

	/** 서버가 만든 Slack 문서: 머리글(채널·보낸 사람·시각) 뒤 빈 줄, 그다음 본문. */
	private ParsedInput readSlack(InputFile file) throws InputReadException {
		String text = TextDecoder.clean(TextDecoder.decode(file.content()));
		String sender = null;
		java.time.OffsetDateTime at = null;
		String body = text;
		int blank = text.indexOf("\n\n");
		if (blank > 0) {
			for (String line : text.substring(0, blank).split("\n")) {
				if (line.startsWith("보낸 사람: ")) {
					sender = line.substring(7).strip();
				}
				else if (line.startsWith("시각: ")) {
					try {
						at = java.time.OffsetDateTime.parse(line.substring(4).strip());
					}
					catch (java.time.format.DateTimeParseException ex) {
						at = null;
					}
				}
			}
			body = text.substring(blank + 2).strip();
		}
		String first = body.lines().findFirst().orElse("").strip();
		String title = first.isEmpty() ? file.filename() : first.length() > 40 ? first.substring(0, 40) + "…" : first;
		return new ParsedInput("Slack: " + title, sender, at, text);
	}

	/** 서버가 만든 메신저 문서: 첫 줄이 "채팅방: 이름", 그다음은 카카오톡 내보내기와 같은 줄 모양. */
	private ParsedInput readChat(InputFile file) throws InputReadException {
		String text = TextDecoder.clean(TextDecoder.decode(file.content()));
		String room = text.lines().findFirst().orElse("").replaceFirst("^채팅방: ", "").strip();
		KakaoTxtParser.Result chat = KakaoTxtParser.parse(text);
		return new ParsedInput("메신저: " + room, null, chat.lastMessageAt(), text);
	}

	private ParsedInput readCsv(InputFile file) throws InputReadException {
		String text = TextDecoder.decode(file.content());
		return new ParsedInput(file.filename(), null, null, TextDecoder.clean(text));
	}

	private ParsedInput readPdf(InputFile file) throws InputReadException {
		try (PDDocument pdf = Loader.loadPDF(file.content())) {
			String text = new PDFTextStripper().getText(pdf).strip();
			// 스캔본처럼 텍스트 층이 없으면 rawText는 null (OCR은 단계 3)
			return new ParsedInput(file.filename(), null, null, text.isEmpty() ? null : TextDecoder.clean(text));
		}
		catch (IOException | RuntimeException ex) {
			throw new InputReadException("PDF를 읽지 못했습니다.", ex);
		}
	}

	private ParsedInput readImage(InputFile file) throws InputReadException {
		byte[] b = file.content();
		boolean png = b.length >= 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G';
		boolean jpeg = b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF;
		if (!png && !jpeg) {
			throw new InputReadException("이미지 파일이 아닙니다. PNG 또는 JPG만 지원합니다.");
		}
		// 글자 읽기(OCR)는 단계 3. 지금은 저장만 한다.
		return new ParsedInput(file.filename(), null, null, null);
	}

}
