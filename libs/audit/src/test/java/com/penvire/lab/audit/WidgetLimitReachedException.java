package com.penvire.lab.audit;

class WidgetLimitReachedException extends WidgetRefusedException {

  private static final long serialVersionUID = 1L;

  WidgetLimitReachedException() {
    super("widget_limit_reached");
  }
}
