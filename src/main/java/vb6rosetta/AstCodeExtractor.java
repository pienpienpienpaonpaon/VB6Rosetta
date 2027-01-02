package vb6rosetta;

import io.proleap.vb6.VisualBasic6Lexer;
import io.proleap.vb6.VisualBasic6Parser;
import io.proleap.vb6.VisualBasic6Parser.AmbiguousIdentifierContext;
import io.proleap.vb6.VisualBasic6Parser.ArgContext;
import io.proleap.vb6.VisualBasic6Parser.ArgListContext;
import io.proleap.vb6.VisualBasic6Parser.AsTypeClauseContext;
import io.proleap.vb6.VisualBasic6Parser.CertainIdentifierContext;
import io.proleap.vb6.VisualBasic6Parser.ICS_S_MembersCallContext;
import io.proleap.vb6.VisualBasic6Parser.ICS_S_ProcedureOrArrayCallContext;
import io.proleap.vb6.VisualBasic6Parser.VisibilityContext;
import io.proleap.vb6.VisualBasic6Parser.VsAddressOfContext;
import io.proleap.vb6.VisualBasic6Parser.VsICSContext;
import io.proleap.vb6.VisualBasic6Parser.VsNewContext;
import io.proleap.vb6.VisualBasic6Parser.WithStmtContext;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.Token;

final class AstCodeExtractor {
    private final CodeFacts facts;
    private final CommonTokenStream tokens;
    private final int firstLine;

    AstCodeExtractor(CodeFacts facts, CommonTokenStream tokens, int firstLine) {
        this.facts = facts;
        this.tokens = tokens;
        this.firstLine = firstLine;
    }

    void collectDeclaredProcedures(ParserRuleContext node) {
        Set<String> names = new HashSet<>();
        collectProcedures(node, names);
        facts.registerDeclaredProcedures(names);
    }

    private void collectProcedures(ParserRuleContext node, Set<String> names) {
        switch (node.getRuleIndex()) {
            case VisualBasic6Parser.RULE_subStmt,
                    VisualBasic6Parser.RULE_functionStmt,
                    VisualBasic6Parser.RULE_propertyGetStmt,
                    VisualBasic6Parser.RULE_propertyLetStmt,
                    VisualBasic6Parser.RULE_propertySetStmt -> {
                AmbiguousIdentifierContext name =
                        node.getRuleContext(AmbiguousIdentifierContext.class, 0);
                if (name != null) {
                    names.add(identifier(name));
                }
            }
            default -> {
                for (int index = 0; index < node.getChildCount(); index++) {
                    if (node.getChild(index) instanceof ParserRuleContext child) {
                        collectProcedures(child, names);
                    }
                }
            }
        }
    }

    void extract(ParserRuleContext node) {
        int line = line(node.getStart());
        switch (node.getRuleIndex()) {
            case VisualBasic6Parser.RULE_subStmt -> procedure(node, "Sub", line);
            case VisualBasic6Parser.RULE_functionStmt -> procedure(node, "Function", line);
            case VisualBasic6Parser.RULE_propertyGetStmt -> procedure(node, "Property Get", line);
            case VisualBasic6Parser.RULE_propertyLetStmt -> procedure(node, "Property Let", line);
            case VisualBasic6Parser.RULE_propertySetStmt -> procedure(node, "Property Set", line);
            case VisualBasic6Parser.RULE_withStmt -> with((WithStmtContext) node, line);
            default -> {
                statement(node, line);
                visitChildren(node);
            }
        }
    }

    private void procedure(ParserRuleContext node, String kind, int line) {
        String name = identifier(node.getRuleContext(AmbiguousIdentifierContext.class, 0));
        VisibilityContext visibility = node.getRuleContext(VisibilityContext.class, 0);
        ArgListContext args = node.getRuleContext(ArgListContext.class, 0);
        List<CodeIr.Parameter> parameters =
                args == null ? List.of() : args.arg().stream().map(this::parameter).toList();
        String returnType = type(node.getRuleContext(AsTypeClauseContext.class, 0));
        facts.startProcedure(name);
        if (args != null) {
            for (int index = 0; index < parameters.size(); index++) {
                facts.parameter(parameters.get(index), line(args.arg(index).getStart()));
            }
        }
        facts.signatureType(returnType, line);
        visitChildren(node);
        facts.finishProcedure(
                kind,
                CodeFacts.scope(visibility == null ? null : visibility.getText()),
                parameters,
                returnType,
                line,
                line(node.getStop()));
    }

    private CodeIr.Parameter parameter(ArgContext arg) {
        String passing =
                arg.BYVAL() != null
                        ? "ByVal"
                        : arg.BYREF() != null
                                ? "ByRef"
                                : arg.PARAMARRAY() != null ? "ParamArray" : "implicit ByRef";
        return new CodeIr.Parameter(
                identifier(arg.ambiguousIdentifier()),
                type(arg.asTypeClause()),
                passing,
                arg.OPTIONAL() != null,
                arg.LPAREN() != null);
    }

    private void with(WithStmtContext with, int line) {
        String target = text(with.implicitCallStmt_InStmt());
        facts.expression(target, line);
        facts.openWith(target);
        visitChildren(with);
        facts.closeWith();
    }

    private void statement(ParserRuleContext node, int line) {
        switch (node.getRuleIndex()) {
            case VisualBasic6Parser.RULE_eventStmt -> facts.eventDeclaration(text(node), line);
            case VisualBasic6Parser.RULE_raiseEventStmt -> facts.eventRaise(text(node), line);
            case VisualBasic6Parser.RULE_declareStmt,
                    VisualBasic6Parser.RULE_constStmt,
                    VisualBasic6Parser.RULE_variableStmt ->
                    facts.declare(text(node), line);
            case VisualBasic6Parser.RULE_letStmt, VisualBasic6Parser.RULE_setStmt ->
                    facts.assignment(text(node), line);
            case VisualBasic6Parser.RULE_loadStmt, VisualBasic6Parser.RULE_unloadStmt ->
                    facts.transfer(text(node), line);
            case VisualBasic6Parser.RULE_onErrorStmt,
                    VisualBasic6Parser.RULE_goToStmt,
                    VisualBasic6Parser.RULE_goSubStmt,
                    VisualBasic6Parser.RULE_resumeStmt ->
                    facts.errorHandling(text(node), line);
            case VisualBasic6Parser.RULE_moduleOption, VisualBasic6Parser.RULE_redimStmt ->
                    facts.expression(text(node), line);
            case VisualBasic6Parser.RULE_openStmt,
                    VisualBasic6Parser.RULE_closeStmt,
                    VisualBasic6Parser.RULE_filecopyStmt,
                    VisualBasic6Parser.RULE_killStmt,
                    VisualBasic6Parser.RULE_seekStmt,
                    VisualBasic6Parser.RULE_getStmt,
                    VisualBasic6Parser.RULE_putStmt,
                    VisualBasic6Parser.RULE_resetStmt,
                    VisualBasic6Parser.RULE_mkdirStmt,
                    VisualBasic6Parser.RULE_rmdirStmt,
                    VisualBasic6Parser.RULE_chDirStmt,
                    VisualBasic6Parser.RULE_chDriveStmt,
                    VisualBasic6Parser.RULE_setattrStmt,
                    VisualBasic6Parser.RULE_lockStmt,
                    VisualBasic6Parser.RULE_unlockStmt,
                    VisualBasic6Parser.RULE_nameStmt,
                    VisualBasic6Parser.RULE_savepictureStmt,
                    VisualBasic6Parser.RULE_inputStmt,
                    VisualBasic6Parser.RULE_lineInputStmt,
                    VisualBasic6Parser.RULE_writeStmt ->
                    facts.fileOperation(text(node), line);
            case VisualBasic6Parser.RULE_printStmt -> {
                String raw = text(node);
                if (CodeFacts.maskStrings(raw).indexOf('#') >= 0) {
                    facts.fileOperation(raw, line);
                } else {
                    facts.expression(raw, line);
                }
            }
            case VisualBasic6Parser.RULE_saveSettingStmt,
                    VisualBasic6Parser.RULE_deleteSettingStmt,
                    VisualBasic6Parser.RULE_explicitCallStmt ->
                    facts.call(text(node), line);
            case VisualBasic6Parser.RULE_implicitCallStmt_InBlock -> {
                if (!isIdentifierLineLabel(node)) {
                    facts.call(text(node), line);
                }
            }
            case VisualBasic6Parser.RULE_valueStmt -> value(node, line);
            case VisualBasic6Parser.RULE_ambiguousIdentifier ->
                    facts.reference(identifier((AmbiguousIdentifierContext) node), line);
            case VisualBasic6Parser.RULE_certainIdentifier ->
                    facts.reference(((CertainIdentifierContext) node).getText(), line);
            default -> {
                // Containers and leaf syntax that do not contribute facts on their own.
            }
        }
    }

    private void value(ParserRuleContext node, int line) {
        if (node instanceof VsICSContext value
                && !(node.getParent() instanceof VsAddressOfContext)
                && !(node.getParent() instanceof VsNewContext)) {
            var expression = value.implicitCallStmt_InStmt();
            var direct = expression.iCS_S_ProcedureOrArrayCall();
            if (direct != null && direct.ambiguousIdentifier() != null) {
                facts.expressionCall(identifier(direct.ambiguousIdentifier()), line);
            }
            var bare = expression.iCS_S_VariableOrProcedureCall();
            if (bare != null && bare.dictionaryCallStmt() == null) {
                facts.expressionReference(identifier(bare.ambiguousIdentifier()), line);
            }
            ICS_S_MembersCallContext members = expression.iCS_S_MembersCall();
            if (members != null) {
                facts.formMemberReads(text(members), line);
                var last = members.iCS_S_MemberCall().getLast();
                ICS_S_ProcedureOrArrayCallContext call = last.iCS_S_ProcedureOrArrayCall();
                if (call != null && call.ambiguousIdentifier() != null) {
                    int start = members.getStart().getTokenIndex();
                    int end = call.ambiguousIdentifier().getStop().getTokenIndex();
                    facts.expressionCall(text(start, end), line);
                } else if (last.iCS_S_VariableOrProcedureCall() != null
                        && members.dictionaryCallStmt() == null) {
                    int start = members.getStart().getTokenIndex();
                    int end =
                            last.iCS_S_VariableOrProcedureCall()
                                    .ambiguousIdentifier()
                                    .getStop()
                                    .getTokenIndex();
                    facts.expressionReference(text(start, end), line);
                }
            }
        }
    }

    private void visitChildren(ParserRuleContext node) {
        for (int index = 0; index < node.getChildCount(); index++) {
            if (node.getChild(index) instanceof ParserRuleContext child) {
                extract(child);
            }
        }
    }

    private String text(ParserRuleContext node) {
        return text(node.getStart().getTokenIndex(), node.getStop().getTokenIndex());
    }

    private boolean isIdentifierLineLabel(ParserRuleContext node) {
        if (!(node instanceof VisualBasic6Parser.ImplicitCallStmt_InBlockContext call)) {
            return false;
        }
        var procedureCall = call.iCS_B_ProcedureCall();
        if (procedureCall == null || procedureCall.argsCall() != null) {
            return false;
        }
        Token next = adjacentDefaultToken(node.getStop().getTokenIndex(), 1);
        if (next == null || next.getType() != VisualBasic6Lexer.COLON) {
            return false;
        }
        Token previous = adjacentDefaultToken(node.getStart().getTokenIndex(), -1);
        return previous == null || previous.getType() == VisualBasic6Lexer.NEWLINE;
    }

    private Token adjacentDefaultToken(int index, int step) {
        int current = index + step;
        while (current >= 0 && current < tokens.size()) {
            Token token = tokens.get(current);
            if (token.getChannel() == Token.DEFAULT_CHANNEL
                    && token.getType() != VisualBasic6Lexer.WS) {
                return token;
            }
            current += step;
        }
        return null;
    }

    private String text(int start, int end) {
        StringBuilder content = new StringBuilder();
        for (int index = start; index <= end; index++) {
            Token token = tokens.get(index);
            if (token.getChannel() == Token.DEFAULT_CHANNEL) {
                if (token.getType() == VisualBasic6Lexer.WS && token.getText().indexOf('\n') >= 0) {
                    content.append(' ');
                } else {
                    content.append(token.getText());
                }
            }
        }
        return content.toString().strip();
    }

    private int line(Token token) {
        return firstLine + token.getLine() - 1;
    }

    private static String type(AsTypeClauseContext clause) {
        return clause == null ? null : clause.type().getText();
    }

    private static String identifier(AmbiguousIdentifierContext identifier) {
        String text = identifier.getText();
        return text.startsWith("[") ? text.substring(1, text.length() - 1) : text;
    }
}
