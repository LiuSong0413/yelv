using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Animation;
using YelvDesktop.Controls;

namespace YelvDesktop.Views;

/// <summary>Dark, branded replacements for the stock WPF dialogs.</summary>
public static class Dialogs
{
    public static string? Prompt(Window? owner, string title, string initial = "", string hint = "")
    {
        var box = new TextBox { Text = initial, MinWidth = 320, Tag = hint, Margin = new Thickness(0, 4, 0, 0) };
        var dialog = Build(owner, title, box, "确定", "取消");
        var result = dialog.ShowDialog() == true ? box.Text.Trim() : null;
        return string.IsNullOrWhiteSpace(result) ? null : result;
    }

    public static bool Confirm(Window? owner, string title, string message, string okText = "确定", bool danger = false)
    {
        var dialog = Build(owner, title, Body(message), okText, "取消", danger);
        return dialog.ShowDialog() == true;
    }

    public static void Info(Window? owner, string title, string message)
    {
        var dialog = Build(owner, title, Body(message), "好", "", false, showCancel: false);
        dialog.ShowDialog();
    }

    static TextBlock Body(string message) => new()
    {
        Text = message,
        TextWrapping = TextWrapping.Wrap,
        Foreground = (Brush)Application.Current.FindResource("TextSecondaryBrush"),
        FontSize = 13,
        LineHeight = 21,
        Margin = new Thickness(0, 2, 0, 0),
        MaxWidth = 460,
    };

    static Window Build(Window? owner, string title, UIElement content, string okText, string cancelText,
        bool danger = false, bool showCancel = true)
    {
        var window = new Window
        {
            Title = title,
            Width = 420,
            SizeToContent = SizeToContent.Height,
            MinHeight = 150,
            WindowStyle = WindowStyle.None,
            AllowsTransparency = true,
            Background = Brushes.Transparent,
            ResizeMode = ResizeMode.NoResize,
            Owner = owner,
            WindowStartupLocation = owner == null ? WindowStartupLocation.CenterScreen : WindowStartupLocation.CenterOwner,
            ShowInTaskbar = false,
        };

        var panel = new StackPanel { Margin = new Thickness(26, 22, 26, 22) };
        panel.Children.Add(new TextBlock
        {
            Text = title,
            FontFamily = (FontFamily)Application.Current.FindResource("BrandFont"),
            FontSize = 19,
            FontWeight = FontWeights.Bold,
            Foreground = Brushes.White,
        });
        var contentHost = new ContentControl { Content = content, Margin = new Thickness(0, 12, 0, 20) };
        panel.Children.Add(contentHost);

        var buttons = new StackPanel { Orientation = Orientation.Horizontal, HorizontalAlignment = HorizontalAlignment.Right };
        if (showCancel && cancelText.Length > 0)
        {
            var cancel = new Button { Content = cancelText, Style = (Style)Application.Current.FindResource("BtnSecondary"), Padding = new Thickness(18, 9, 18, 9) };
            cancel.Click += (_, _) => window.DialogResult = false;
            buttons.Children.Add(cancel);
        }
        var ok = new Button
        {
            Content = okText,
            Margin = new Thickness(10, 0, 0, 0),
            Padding = new Thickness(20, 9, 20, 9),
            Style = (Style)Application.Current.FindResource("BtnPrimary"),
        };
        if (danger) ok.Background = (Brush)Application.Current.FindResource("DangerBrush");
        ok.Click += (_, _) => window.DialogResult = true;
        buttons.Children.Add(ok);
        panel.Children.Add(buttons);

        var card = new Border
        {
            Background = new SolidColorBrush(Color.FromRgb(0x1E, 0x1E, 0x1E)),
            CornerRadius = new CornerRadius(16),
            Child = panel,
            Effect = new System.Windows.Media.Effects.DropShadowEffect
            {
                BlurRadius = 30,
                ShadowDepth = 10,
                Opacity = 0.55,
                Color = Colors.Black,
            },
        };
        window.Content = card;
        window.Loaded += (_, _) =>
        {
            card.Opacity = 0;
            var slide = card.RenderTransform = new TranslateTransform(0, 10);
            card.BeginAnimation(UIElement.OpacityProperty, new DoubleAnimation(0, 1, TimeSpan.FromMilliseconds(140)));
            ((TranslateTransform)slide).BeginAnimation(TranslateTransform.YProperty,
                new DoubleAnimation(10, 0, TimeSpan.FromMilliseconds(160)) { EasingFunction = new CubicEase { EasingMode = EasingMode.EaseOut } });
            if (content is TextBox box) { box.Focus(); box.SelectAll(); }
            else if (showCancel) window.MoveFocus(new System.Windows.Input.TraversalRequest(System.Windows.Input.FocusNavigationDirection.Next));
        };
        window.PreviewKeyDown += (_, e) =>
        {
            if (e.Key == System.Windows.Input.Key.Escape) { window.DialogResult = false; e.Handled = true; }
            else if (e.Key == System.Windows.Input.Key.Enter && content is not TextBox) { window.DialogResult = true; e.Handled = true; }
        };
        if (content is TextBox input)
        {
            input.KeyDown += (_, e) =>
            {
                if (e.Key == System.Windows.Input.Key.Enter) { window.DialogResult = true; e.Handled = true; }
            };
        }
        return window;
    }
}
