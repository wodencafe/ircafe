package cafe.woden.ircclient.ui.util;

/** UIManager, FlatLaf, and Nimbus color/default keys used by the Swing UI. */
public final class UiColorKeys {

  public static final String FLAT_BACKGROUND = "@background";
  public static final String FLAT_FOREGROUND = "@foreground";
  public static final String FLAT_COMPONENT_BACKGROUND = "@componentBackground";
  public static final String FLAT_BUTTON_BACKGROUND = "@buttonBackground";
  public static final String FLAT_MENU_BACKGROUND = "@menuBackground";
  public static final String ACCENT_COLOR = "@accentColor";
  public static final String ACCENT_BASE_COLOR = "@accentBaseColor";
  public static final String ACCENT_BASE_2_COLOR = "@accentBase2Color";

  /**
   * The accent in force right now: the user's accent where it applies, otherwise the theme's own.
   * Published by the theme layer on every theme or appearance change, for any look and feel.
   */
  public static final String EFFECTIVE_ACCENT_COLOR = "ircafe.effectiveAccentColor";

  public static final String CONTROL = "control";
  public static final String INFO = "info";
  public static final String MENU = "menu";
  public static final String TEXT = "text";
  public static final String TEXT_FOREGROUND = "textForeground";
  public static final String TEXT_TEXT = "textText";
  public static final String TEXT_HIGHLIGHT = "textHighlight";
  public static final String TEXT_HIGHLIGHT_TEXT = "textHighlightText";
  public static final String CONTROL_TEXT = "controlText";
  public static final String CONTROL_DK_SHADOW = "controlDkShadow";
  public static final String CONTROL_SHADOW = "controlShadow";
  public static final String CONTROL_LT_HIGHLIGHT = "controlLtHighlight";

  public static final String NIMBUS_BASE = "nimbusBase";
  public static final String NIMBUS_BLUE_GREY = "nimbusBlueGrey";
  public static final String NIMBUS_BORDER = "nimbusBorder";
  public static final String NIMBUS_LIGHT_BACKGROUND = "nimbusLightBackground";
  public static final String NIMBUS_FOCUS = "nimbusFocus";
  public static final String NIMBUS_SELECTION_BACKGROUND = "nimbusSelectionBackground";
  public static final String NIMBUS_SELECTED_TEXT = "nimbusSelectedText";
  public static final String NIMBUS_DISABLED_TEXT = "nimbusDisabledText";
  public static final String NIMBUS_INFO_BLUE = "nimbusInfoBlue";
  public static final String NIMBUS_ALERT_YELLOW = "nimbusAlertYellow";
  public static final String NIMBUS_ORANGE = "nimbusOrange";
  public static final String NIMBUS_RED = "nimbusRed";
  public static final String NIMBUS_GREEN = "nimbusGreen";

  public static final String LABEL_FOREGROUND = "Label.foreground";
  public static final String LABEL_DISABLED_FOREGROUND = "Label.disabledForeground";
  public static final String LABEL_ERROR_FOREGROUND = "Label.errorForeground";
  public static final String PANEL_BACKGROUND = "Panel.background";

  public static final String COMPONENT_FOCUS_COLOR = "Component.focusColor";
  public static final String COMPONENT_ACCENT_COLOR = "Component.accentColor";
  public static final String COMPONENT_LINK_COLOR = "Component.linkColor";
  public static final String COMPONENT_BORDER_COLOR = "Component.borderColor";
  public static final String COMPONENT_DISABLED_FOREGROUND = "Component.disabledForeground";
  public static final String COMPONENT_WARNING_COLOR = "Component.warningColor";
  public static final String COMPONENT_WARNING_OUTLINE_COLOR = "Component.warning.outlineColor";
  public static final String COMPONENT_WARNING_BORDER_COLOR = "Component.warning.borderColor";
  public static final String COMPONENT_WARNING_FOCUSED_BORDER_COLOR =
      "Component.warning.focusedBorderColor";
  public static final String COMPONENT_WARNING_FOCUS_COLOR = "Component.warning.focusColor";
  public static final String COMPONENT_ERROR_COLOR = "Component.errorColor";
  public static final String COMPONENT_ERROR_BACKGROUND = "Component.error.background";
  public static final String COMPONENT_ERROR_FOREGROUND = "Component.error.foreground";
  public static final String COMPONENT_ERROR_OUTLINE_COLOR = "Component.error.outlineColor";
  public static final String COMPONENT_ERROR_BORDER_COLOR = "Component.error.borderColor";
  public static final String COMPONENT_ERROR_FOCUSED_BORDER_COLOR =
      "Component.error.focusedBorderColor";
  public static final String COMPONENT_ERROR_FOCUS_COLOR = "Component.error.focusColor";

  public static final String FOCUS_COLOR = "Focus.color";
  public static final String ACTIONS_BLUE = "Actions.Blue";
  public static final String ACTIONS_RED = "Actions.Red";

  public static final String TEXT_FIELD_BACKGROUND = "TextField.background";
  public static final String TEXT_FIELD_FOREGROUND = "TextField.foreground";
  public static final String TEXT_FIELD_BORDER_COLOR = "TextField.borderColor";
  public static final String TEXT_FIELD_ERROR_BACKGROUND = "TextField.error.background";
  public static final String TEXT_FIELD_INACTIVE_BACKGROUND = "TextField.inactiveBackground";
  public static final String TEXT_FIELD_SELECTION_BACKGROUND = "TextField.selectionBackground";
  public static final String TEXT_FIELD_SELECTION_FOREGROUND = "TextField.selectionForeground";
  public static final String TEXT_AREA_BACKGROUND = "TextArea.background";
  public static final String TEXT_AREA_FOREGROUND = "TextArea.foreground";
  public static final String TEXT_COMPONENT_BACKGROUND = "TextComponent.background";
  public static final String TEXT_COMPONENT_FOREGROUND = "TextComponent.foreground";
  public static final String TEXT_COMPONENT_SELECTION_BACKGROUND =
      "TextComponent.selectionBackground";
  public static final String TEXT_COMPONENT_SELECTION_FOREGROUND =
      "TextComponent.selectionForeground";
  public static final String TEXT_PANE_BACKGROUND = "TextPane.background";
  public static final String TEXT_PANE_FOREGROUND = "TextPane.foreground";
  public static final String TEXT_PANE_SELECTION_BACKGROUND = "TextPane.selectionBackground";
  public static final String TEXT_PANE_SELECTION_FOREGROUND = "TextPane.selectionForeground";
  public static final String PASSWORD_FIELD_BACKGROUND = "PasswordField.background";
  public static final String PASSWORD_FIELD_FOREGROUND = "PasswordField.foreground";
  public static final String PASSWORD_FIELD_BORDER_COLOR = "PasswordField.borderColor";
  public static final String PASSWORD_FIELD_INACTIVE_BACKGROUND =
      "PasswordField.inactiveBackground";
  public static final String FORMATTED_TEXT_FIELD_BACKGROUND = "FormattedTextField.background";
  public static final String FORMATTED_TEXT_FIELD_FOREGROUND = "FormattedTextField.foreground";
  public static final String FORMATTED_TEXT_FIELD_BORDER_COLOR = "FormattedTextField.borderColor";
  public static final String FORMATTED_TEXT_FIELD_INACTIVE_BACKGROUND =
      "FormattedTextField.inactiveBackground";
  public static final String EDITOR_PANE_BACKGROUND = "EditorPane.background";
  public static final String EDITOR_PANE_FOREGROUND = "EditorPane.foreground";

  public static final String COMBO_BOX_BACKGROUND = "ComboBox.background";
  public static final String COMBO_BOX_FOREGROUND = "ComboBox.foreground";
  public static final String COMBO_BOX_DISABLED = "ComboBox.disabled";
  public static final String COMBO_BOX_DISABLED_TEXT = "ComboBox.disabledText";
  public static final String COMBO_BOX_SELECTION_BACKGROUND = "ComboBox.selectionBackground";
  public static final String COMBO_BOX_SELECTION_FOREGROUND = "ComboBox.selectionForeground";
  public static final String COMBO_BOX_LIST_RENDERER_BACKGROUND =
      "ComboBox:\"ComboBox.listRenderer\".background";
  public static final String COMBO_BOX_LIST_RENDERER_TEXT_FOREGROUND =
      "ComboBox:\"ComboBox.listRenderer\".textForeground";
  public static final String COMBO_BOX_LIST_RENDERER_SELECTED_BACKGROUND =
      "ComboBox:\"ComboBox.listRenderer\"[Selected].background";
  public static final String COMBO_BOX_LIST_RENDERER_SELECTED_TEXT_FOREGROUND =
      "ComboBox:\"ComboBox.listRenderer\"[Selected].textForeground";
  public static final String COMBO_BOX_RENDERER_BACKGROUND =
      "ComboBox:\"ComboBox.renderer\".background";
  public static final String COMBO_BOX_RENDERER_TEXT_FOREGROUND =
      "ComboBox:\"ComboBox.renderer\".textForeground";
  public static final String COMBO_BOX_RENDERER_SELECTED_BACKGROUND =
      "ComboBox:\"ComboBox.renderer\"[Selected].background";
  public static final String COMBO_BOX_RENDERER_SELECTED_TEXT_FOREGROUND =
      "ComboBox:\"ComboBox.renderer\"[Selected].textForeground";
  public static final String COMBO_BOX_RENDERER_DISABLED_TEXT_FOREGROUND =
      "ComboBox:\"ComboBox.renderer\"[Disabled].textForeground";
  public static final String COMBO_BOX_TEXT_FIELD_BACKGROUND =
      "ComboBox:\"ComboBox.textField\".background";
  public static final String COMBO_BOX_TEXT_FIELD_TEXT_FOREGROUND =
      "ComboBox:\"ComboBox.textField\".textForeground";
  public static final String COMBO_BOX_TEXT_FIELD_SELECTED_TEXT_FOREGROUND =
      "ComboBox:\"ComboBox.textField\"[Selected].textForeground";
  public static final String COMBO_BOX_ARROW_BUTTON_BACKGROUND =
      "ComboBox:\"ComboBox.arrowButton\".background";
  public static final String COMBO_BOX_ARROW_BUTTON_FOREGROUND =
      "ComboBox:\"ComboBox.arrowButton\".foreground";

  public static final String BUTTON_BACKGROUND = "Button.background";
  public static final String BUTTON_FOREGROUND = "Button.foreground";
  public static final String BUTTON_DISABLED_TEXT = "Button.disabledText";
  public static final String BUTTON_SELECT = "Button.select";
  public static final String BUTTON_DEFAULT_FOCUS_COLOR = "Button.default.focusColor";
  public static final String BUTTON_ENABLED_TEXT_FOREGROUND = "Button[Enabled].textForeground";
  public static final String BUTTON_DISABLED_TEXT_FOREGROUND = "Button[Disabled].textForeground";
  public static final String BUTTON_PRESSED_TEXT_FOREGROUND = "Button[Pressed].textForeground";
  public static final String BUTTON_DEFAULT_TEXT_FOREGROUND = "Button[Default].textForeground";
  public static final String BUTTON_DEFAULT_PRESSED_TEXT_FOREGROUND =
      "Button[Default+Pressed].textForeground";
  public static final String TOGGLE_BUTTON_BACKGROUND = "ToggleButton.background";
  public static final String TOGGLE_BUTTON_FOREGROUND = "ToggleButton.foreground";
  public static final String TOGGLE_BUTTON_DISABLED_TEXT = "ToggleButton.disabledText";
  public static final String TOGGLE_BUTTON_SELECT = "ToggleButton.select";
  public static final String CHECK_BOX_BACKGROUND = "CheckBox.background";
  public static final String CHECK_BOX_FOREGROUND = "CheckBox.foreground";
  public static final String CHECK_BOX_DISABLED_TEXT = "CheckBox.disabledText";
  public static final String RADIO_BUTTON_BACKGROUND = "RadioButton.background";
  public static final String RADIO_BUTTON_FOREGROUND = "RadioButton.foreground";
  public static final String RADIO_BUTTON_DISABLED_TEXT = "RadioButton.disabledText";

  public static final String LIST_BACKGROUND = "List.background";
  public static final String LIST_FOREGROUND = "List.foreground";
  public static final String LIST_SELECTION_BACKGROUND = "List.selectionBackground";
  public static final String LIST_SELECTION_FOREGROUND = "List.selectionForeground";
  public static final String TABLE_BACKGROUND = "Table.background";
  public static final String TABLE_FOREGROUND = "Table.foreground";
  public static final String TABLE_GRID_COLOR = "Table.gridColor";
  public static final String TABLE_SELECTION_BACKGROUND = "Table.selectionBackground";
  public static final String TABLE_SELECTION_FOREGROUND = "Table.selectionForeground";
  public static final String TABLE_HEADER_BACKGROUND = "TableHeader.background";
  public static final String TABLE_HEADER_FOREGROUND = "TableHeader.foreground";
  public static final String TABLE_HEADER_RENDERER_BACKGROUND =
      "TableHeader:\"TableHeader.renderer\".background";
  public static final String TABLE_HEADER_RENDERER_FOREGROUND =
      "TableHeader:\"TableHeader.renderer\".foreground";
  public static final String TREE_BACKGROUND = "Tree.background";
  public static final String TREE_TEXT_BACKGROUND = "Tree.textBackground";
  public static final String TREE_TEXT_FOREGROUND = "Tree.textForeground";
  public static final String TREE_SELECTION_BACKGROUND = "Tree.selectionBackground";
  public static final String TREE_SELECTION_FOREGROUND = "Tree.selectionForeground";
  public static final String TREE_SELECTION_BORDER_COLOR = "Tree.selectionBorderColor";

  public static final String MENU_BAR_BACKGROUND = "MenuBar.background";
  public static final String MENU_BAR_FOREGROUND = "MenuBar.foreground";
  public static final String MENU_BAR_BORDER_COLOR = "MenuBar.borderColor";
  public static final String MENU_BACKGROUND = "Menu.background";
  public static final String MENU_FOREGROUND = "Menu.foreground";
  public static final String MENU_SELECTION_BACKGROUND = "Menu.selectionBackground";
  public static final String MENU_SELECTION_FOREGROUND = "Menu.selectionForeground";
  public static final String MENU_DISABLED_FOREGROUND = "Menu.disabledForeground";
  public static final String MENU_BAR_MENU_ENABLED_TEXT_FOREGROUND =
      "MenuBar:Menu[Enabled].textForeground";
  public static final String MENU_BAR_MENU_DISABLED_TEXT_FOREGROUND =
      "MenuBar:Menu[Disabled].textForeground";
  public static final String MENU_BAR_MENU_SELECTED_TEXT_FOREGROUND =
      "MenuBar:Menu[Selected].textForeground";
  public static final String MENU_ENABLED_TEXT_FOREGROUND = "Menu[Enabled].textForeground";
  public static final String MENU_DISABLED_TEXT_FOREGROUND = "Menu[Disabled].textForeground";
  public static final String MENU_ENABLED_SELECTED_TEXT_FOREGROUND =
      "Menu[Enabled+Selected].textForeground";
  public static final String MENU_ACCELERATOR_MOUSE_OVER_TEXT_FOREGROUND =
      "Menu:MenuItemAccelerator[MouseOver].textForeground";
  public static final String MENU_ITEM_BACKGROUND = "MenuItem.background";
  public static final String MENU_ITEM_FOREGROUND = "MenuItem.foreground";
  public static final String MENU_ITEM_SELECTION_BACKGROUND = "MenuItem.selectionBackground";
  public static final String MENU_ITEM_SELECTION_FOREGROUND = "MenuItem.selectionForeground";
  public static final String MENU_ITEM_DISABLED_FOREGROUND = "MenuItem.disabledForeground";
  public static final String MENU_ITEM_ENABLED_TEXT_FOREGROUND = "MenuItem[Enabled].textForeground";
  public static final String MENU_ITEM_DISABLED_TEXT_FOREGROUND =
      "MenuItem[Disabled].textForeground";
  public static final String MENU_ITEM_MOUSE_OVER_TEXT_FOREGROUND =
      "MenuItem[MouseOver].textForeground";
  public static final String MENU_ITEM_ACCELERATOR_ENABLED_TEXT_FOREGROUND =
      "MenuItem:MenuItemAccelerator[Enabled].textForeground";
  public static final String MENU_ITEM_ACCELERATOR_MOUSE_OVER_TEXT_FOREGROUND =
      "MenuItem:MenuItemAccelerator[MouseOver].textForeground";
  public static final String MENU_ITEM_ACCELERATOR_DISABLED_TEXT_FOREGROUND =
      "MenuItem:MenuItemAccelerator[Disabled].textForeground";
  public static final String CHECK_BOX_MENU_ITEM_BACKGROUND = "CheckBoxMenuItem.background";
  public static final String CHECK_BOX_MENU_ITEM_FOREGROUND = "CheckBoxMenuItem.foreground";
  public static final String CHECK_BOX_MENU_ITEM_SELECTION_BACKGROUND =
      "CheckBoxMenuItem.selectionBackground";
  public static final String CHECK_BOX_MENU_ITEM_SELECTION_FOREGROUND =
      "CheckBoxMenuItem.selectionForeground";
  public static final String CHECK_BOX_MENU_ITEM_DISABLED_FOREGROUND =
      "CheckBoxMenuItem.disabledForeground";
  public static final String CHECK_BOX_MENU_ITEM_ENABLED_TEXT_FOREGROUND =
      "CheckBoxMenuItem[Enabled].textForeground";
  public static final String CHECK_BOX_MENU_ITEM_DISABLED_TEXT_FOREGROUND =
      "CheckBoxMenuItem[Disabled].textForeground";
  public static final String CHECK_BOX_MENU_ITEM_MOUSE_OVER_TEXT_FOREGROUND =
      "CheckBoxMenuItem[MouseOver].textForeground";
  public static final String CHECK_BOX_MENU_ITEM_MOUSE_OVER_SELECTED_TEXT_FOREGROUND =
      "CheckBoxMenuItem[MouseOver+Selected].textForeground";
  public static final String CHECK_BOX_MENU_ITEM_ACCELERATOR_ENABLED_TEXT_FOREGROUND =
      "CheckBoxMenuItem:MenuItemAccelerator[Enabled].textForeground";
  public static final String CHECK_BOX_MENU_ITEM_ACCELERATOR_MOUSE_OVER_TEXT_FOREGROUND =
      "CheckBoxMenuItem:MenuItemAccelerator[MouseOver].textForeground";
  public static final String CHECK_BOX_MENU_ITEM_ACCELERATOR_DISABLED_TEXT_FOREGROUND =
      "CheckBoxMenuItem:MenuItemAccelerator[Disabled].textForeground";
  public static final String RADIO_BUTTON_MENU_ITEM_BACKGROUND = "RadioButtonMenuItem.background";
  public static final String RADIO_BUTTON_MENU_ITEM_FOREGROUND = "RadioButtonMenuItem.foreground";
  public static final String RADIO_BUTTON_MENU_ITEM_SELECTION_BACKGROUND =
      "RadioButtonMenuItem.selectionBackground";
  public static final String RADIO_BUTTON_MENU_ITEM_SELECTION_FOREGROUND =
      "RadioButtonMenuItem.selectionForeground";
  public static final String RADIO_BUTTON_MENU_ITEM_DISABLED_FOREGROUND =
      "RadioButtonMenuItem.disabledForeground";
  public static final String RADIO_BUTTON_MENU_ITEM_ENABLED_TEXT_FOREGROUND =
      "RadioButtonMenuItem[Enabled].textForeground";
  public static final String RADIO_BUTTON_MENU_ITEM_DISABLED_TEXT_FOREGROUND =
      "RadioButtonMenuItem[Disabled].textForeground";
  public static final String RADIO_BUTTON_MENU_ITEM_MOUSE_OVER_TEXT_FOREGROUND =
      "RadioButtonMenuItem[MouseOver].textForeground";
  public static final String RADIO_BUTTON_MENU_ITEM_MOUSE_OVER_SELECTED_TEXT_FOREGROUND =
      "RadioButtonMenuItem[MouseOver+Selected].textForeground";
  public static final String RADIO_BUTTON_MENU_ITEM_ACCELERATOR_ENABLED_TEXT_FOREGROUND =
      "RadioButtonMenuItem:MenuItemAccelerator[Enabled].textForeground";
  public static final String RADIO_BUTTON_MENU_ITEM_ACCELERATOR_MOUSE_OVER_TEXT_FOREGROUND =
      "RadioButtonMenuItem:MenuItemAccelerator[MouseOver].textForeground";
  public static final String RADIO_BUTTON_MENU_ITEM_ACCELERATOR_DISABLED_TEXT_FOREGROUND =
      "RadioButtonMenuItem:MenuItemAccelerator[Disabled].textForeground";

  public static final String POPUP_MENU_BACKGROUND = "PopupMenu.background";
  public static final String POPUP_MENU_FOREGROUND = "PopupMenu.foreground";
  public static final String POPUP_MENU_BORDER_COLOR = "PopupMenu.borderColor";
  public static final String POPUP_MENU_SEPARATOR_FOREGROUND = "PopupMenuSeparator.foreground";
  public static final String POPUP_MENU_SEPARATOR_BACKGROUND = "PopupMenuSeparator.background";
  public static final String SEPARATOR_FOREGROUND = "Separator.foreground";
  public static final String SEPARATOR_BACKGROUND = "Separator.background";
  public static final String TOOL_BAR_SEPARATOR_COLOR = "ToolBar.separatorColor";
  public static final String SPLIT_PANE_BACKGROUND = "SplitPane.background";
  public static final String SPLIT_PANE_FOREGROUND = "SplitPane.foreground";
  public static final String SPLIT_PANE_DIVIDER_DRAGGING_COLOR = "SplitPaneDivider.draggingColor";
  public static final String SCROLL_PANE_BORDER_COLOR = "ScrollPane.borderColor";
  public static final String VIEWPORT_BACKGROUND = "Viewport.background";
  public static final String VIEWPORT_FOREGROUND = "Viewport.foreground";
  public static final String SPINNER_BACKGROUND = "Spinner.background";
  public static final String SPINNER_FOREGROUND = "Spinner.foreground";
  public static final String SPINNER_FORMATTED_TEXT_FIELD_BACKGROUND =
      "Spinner:Panel:\"Spinner.formattedTextField\".background";
  public static final String SPINNER_FORMATTED_TEXT_FIELD_FOREGROUND =
      "Spinner:Panel:\"Spinner.formattedTextField\".foreground";
  public static final String TOOL_TIP_BACKGROUND = "ToolTip.background";
  public static final String TOOL_TIP_FOREGROUND = "ToolTip.foreground";
  public static final String TABBED_PANE_BACKGROUND = "TabbedPane.background";
  public static final String TABBED_PANE_FOREGROUND = "TabbedPane.foreground";
  public static final String TABBED_PANE_DISABLED = "TabbedPane.disabled";
  public static final String TABBED_PANE_DISABLED_TEXT = "TabbedPane.disabledText";
  public static final String TABBED_PANE_DARK_SHADOW = "TabbedPane.darkShadow";
  public static final String TABBED_PANE_HIGHLIGHT = "TabbedPane.highlight";
  public static final String TABBED_PANE_SHADOW = "TabbedPane.shadow";
  public static final String TABBED_PANE_FOCUS = "TabbedPane.focus";
  public static final String TABBED_PANE_TAB_DISABLED_TEXT_FOREGROUND =
      "TabbedPane:TabbedPaneTab[Disabled].textForeground";
  public static final String TABBED_PANE_TAB_ENABLED_TEXT_FOREGROUND =
      "TabbedPane:TabbedPaneTab[Enabled].textForeground";
  public static final String TABBED_PANE_TAB_MOUSE_OVER_TEXT_FOREGROUND =
      "TabbedPane:TabbedPaneTab[Enabled+MouseOver].textForeground";
  public static final String TABBED_PANE_TAB_PRESSED_TEXT_FOREGROUND =
      "TabbedPane:TabbedPaneTab[Enabled+Pressed].textForeground";
  public static final String TABBED_PANE_TAB_SELECTED_TEXT_FOREGROUND =
      "TabbedPane:TabbedPaneTab[Selected].textForeground";
  public static final String TABBED_PANE_TAB_MOUSE_OVER_SELECTED_TEXT_FOREGROUND =
      "TabbedPane:TabbedPaneTab[MouseOver+Selected].textForeground";
  public static final String TABBED_PANE_TAB_PRESSED_SELECTED_TEXT_FOREGROUND =
      "TabbedPane:TabbedPaneTab[Pressed+Selected].textForeground";
  public static final String TABBED_PANE_TAB_FOCUSED_SELECTED_TEXT_FOREGROUND =
      "TabbedPane:TabbedPaneTab[Focused+Selected].textForeground";
  public static final String TABBED_PANE_TAB_FOCUSED_MOUSE_OVER_SELECTED_TEXT_FOREGROUND =
      "TabbedPane:TabbedPaneTab[Focused+MouseOver+Selected].textForeground";
  public static final String TABBED_PANE_TAB_FOCUSED_PRESSED_SELECTED_TEXT_FOREGROUND =
      "TabbedPane:TabbedPaneTab[Focused+Pressed+Selected].textForeground";
  public static final String PROGRESS_BAR_BACKGROUND = "ProgressBar.background";

  private UiColorKeys() {}
}
