package com.project.assistant.input;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.time.OffsetDateTime;
import java.util.Date;
import java.util.Properties;
import java.util.regex.Pattern;

import jakarta.mail.Address;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeUtility;

/** .eml에서 머리말과 본문을 읽는다. 본문은 text/plain을 우선하고, 없으면 text/html에서 태그를 걷어 낸다. */
final class EmlParser {

	private static final Session SESSION = Session.getInstance(new Properties());

	private static final Pattern TAGS = Pattern.compile("<[^>]*>");

	private static final Pattern STYLE_OR_SCRIPT = Pattern.compile("(?is)<(style|script)[^>]*>.*?</\\1>");

	record Result(String subject, String from, String to, OffsetDateTime date, String body) {
	}

	private EmlParser() {
	}

	static Result parse(byte[] content) throws InputReadException {
		try {
			MimeMessage message = new MimeMessage(SESSION, new ByteArrayInputStream(content));
			String subject = message.getSubject();
			String from = join(message.getFrom());
			String to = join(message.getAllRecipients());
			Date sent = message.getSentDate();
			if ((subject == null || subject.isBlank()) && from == null && sent == null) {
				throw new InputReadException("메일 형식이 아닙니다. 보낸 사람, 제목, 날짜를 찾지 못했습니다.");
			}
			OffsetDateTime date = sent == null ? null : sent.toInstant().atZone(KakaoTxtParser.ZONE).toOffsetDateTime();
			String plain = findText(message, "text/plain");
			String body = plain != null ? plain : htmlToText(findText(message, "text/html"));
			return new Result(subject, from, to, date, body == null ? "" : body.strip());
		}
		catch (MessagingException | IOException ex) {
			throw new InputReadException("메일을 읽지 못했습니다.", ex);
		}
	}

	private static String join(Address[] addresses) {
		if (addresses == null || addresses.length == 0) {
			return null;
		}
		StringBuilder sb = new StringBuilder();
		for (Address address : addresses) {
			if (!sb.isEmpty()) {
				sb.append(", ");
			}
			sb.append(address instanceof InternetAddress ia ? ia.toUnicodeString() : address.toString());
		}
		return decode(sb.toString());
	}

	/** 머리말 값에 남은 인코딩 표기를 풀어 준다. */
	private static String decode(String value) {
		try {
			return MimeUtility.decodeText(value);
		}
		catch (UnsupportedEncodingException ex) {
			return value;
		}
	}

	private static String findText(Part part, String mime) throws MessagingException, IOException {
		if (part.isMimeType(mime) && !Part.ATTACHMENT.equalsIgnoreCase(part.getDisposition())) {
			Object content = part.getContent();
			return content == null ? null : content.toString();
		}
		if (part.isMimeType("multipart/*")) {
			Multipart multipart = (Multipart) part.getContent();
			for (int i = 0; i < multipart.getCount(); i++) {
				String found = findText(multipart.getBodyPart(i), mime);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}

	private static String htmlToText(String html) {
		if (html == null) {
			return null;
		}
		String withoutBlocks = STYLE_OR_SCRIPT.matcher(html).replaceAll(" ");
		String breaks = withoutBlocks.replaceAll("(?i)<br\\s*/?>|</p>|</div>|</tr>|</li>", "\n");
		String text = TAGS.matcher(breaks).replaceAll("");
		return text.replace("&nbsp;", " ")
			.replace("&lt;", "<")
			.replace("&gt;", ">")
			.replace("&quot;", "\"")
			.replace("&amp;", "&")
			.replaceAll("[ \\t]+\n", "\n")
			.replaceAll("\n{3,}", "\n\n");
	}

}
