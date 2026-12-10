package com.project.assistant.document;

import java.util.Locale;
import java.util.Optional;

/** 계약의 DocumentFileType. 종류는 확장자로 판정한다. */
public enum FileType {

	EML("eml"), KAKAO_TXT("kakao_txt"), IMAGE("image"), PDF("pdf"), CSV("csv"), SLACK_MSG("slack_msg"), CHAT_MSG("chat_msg");

	private final String value;

	FileType(String value) {
		this.value = value;
	}

	/** DB와 JSON에 쓰는 값 */
	public String value() {
		return value;
	}

	public static FileType fromValue(String value) {
		for (FileType type : values()) {
			if (type.value.equals(value)) {
				return type;
			}
		}
		throw new IllegalArgumentException("알 수 없는 파일 종류: " + value);
	}

	/** 파일 이름의 확장자로 종류를 정한다. 지원하지 않는 확장자면 비어 있다. */
	public static Optional<FileType> fromFilename(String filename) {
		if (filename == null) {
			return Optional.empty();
		}
		int dot = filename.lastIndexOf('.');
		if (dot < 0) {
			return Optional.empty();
		}
		return switch (filename.substring(dot + 1).toLowerCase(Locale.ROOT)) {
			case "eml" -> Optional.of(EML);
			case "txt" -> Optional.of(KAKAO_TXT);
			case "png", "jpg", "jpeg" -> Optional.of(IMAGE);
			case "pdf" -> Optional.of(PDF);
			case "csv" -> Optional.of(CSV);
			default -> Optional.empty();
		};
	}

}
