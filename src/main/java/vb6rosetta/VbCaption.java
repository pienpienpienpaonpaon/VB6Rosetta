package vb6rosetta;

record VbCaption(String text, String accessKey, int accessKeyIndex) {
    static VbCaption parse(String caption) {
        var text = new StringBuilder();
        String accessKey = null;
        int accessKeyIndex = -1;
        for (int index = 0; index < caption.length(); index++) {
            char character = caption.charAt(index);
            if (character != '&' || index + 1 == caption.length()) {
                text.append(character);
                continue;
            }
            int next = caption.codePointAt(index + 1);
            if (next == '&') {
                text.append('&');
                index++;
            } else if (Character.isWhitespace(next)) {
                text.append('&');
            } else if (accessKey == null) {
                accessKey = Character.toString(next);
                accessKeyIndex = text.length();
            }
        }
        return new VbCaption(text.toString(), accessKey, accessKeyIndex);
    }
}
