package com.project.assistant.input;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/** 텍스트 파일을 UTF-8(BOM 포함)로 읽고, 안 되면 CP949로 읽는다. */
final class TextDecoder {

	private static final Charset CP949 = Charset.forName("x-windows-949");

	private TextDecoder() {
	}

	static String decode(byte[] bytes) throws InputReadException {
		int offset = hasBom(bytes) ? 3 : 0;
		try {
			return StandardCharsets.UTF_8.newDecoder()
				.onMalformedInput(CodingErrorAction.REPORT)
				.onUnmappableCharacter(CodingErrorAction.REPORT)
				.decode(ByteBuffer.wrap(bytes, offset, bytes.length - offset))
				.toString();
		}
		catch (CharacterCodingException ex) {
			try {
				return CP949.newDecoder()
					.onMalformedInput(CodingErrorAction.REPORT)
					.onUnmappableCharacter(CodingErrorAction.REPORT)
					.decode(ByteBuffer.wrap(bytes))
					.toString();
			}
			catch (CharacterCodingException second) {
				throw new InputReadException("글자 인코딩을 읽지 못했습니다. UTF-8 또는 CP949 파일만 지원합니다.", second);
			}
		}
	}

	private static boolean hasBom(byte[] bytes) {
		return bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF;
	}

	/** DB(PostgreSQL)가 받지 못하는 NUL 문자를 없애고 줄바꿈을 \n으로 통일한다. */
	static String clean(String text) {
		return text.replace("\u0000", "").replace("\r\n", "\n");
	}

}
