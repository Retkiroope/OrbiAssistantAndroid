# Creates "Jarvis.lnk" (in this folder and in the Start menu)
# pointing at Jarvis.exe, with the same taskbar ID the app uses
# (APP_ID in Jarvis.pyw). Pin THAT shortcut: the running window then groups
# under the pinned icon instead of showing a second "Python" icon.
# Run again if you move this folder:  right-click > Run with PowerShell
# -StartMenuDir: where the Start-menu copy goes (the public Jarvis installer uses it; default = your Start menu)
param([string]$StartMenuDir = "", [string]$Name = "Orbi", [string]$AppIdOverride = "", [switch]$Web)
$ErrorActionPreference = "Stop"
$dir    = Split-Path -Parent $MyInvocation.MyCommand.Path
$exeName = if ($Web) { "OrbiWeb.exe" } else { "Orbi.exe" }
if ($Web -and $Name -eq "Orbi") { $Name = "OrbiWeb" }
$exe    = Join-Path $dir $exeName
$icon   = Join-Path $dir "icon.ico"
$appId  = "Orbi.Assistant"
if ($AppIdOverride) { $appId = $AppIdOverride }      # the public Orbi: "Orbi.Public"

Add-Type -TypeDefinition @"
using System;
using System.Runtime.InteropServices;
using System.Runtime.InteropServices.ComTypes;
using System.Text;

public static class AppIdShortcut
{
    [ComImport, Guid("000214F9-0000-0000-C000-000000000046"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface IShellLinkW
    {
        void GetPath([Out, MarshalAs(UnmanagedType.LPWStr)] StringBuilder f, int cch, IntPtr fd, int flags);
        void GetIDList(out IntPtr ppidl);
        void SetIDList(IntPtr pidl);
        void GetDescription([Out, MarshalAs(UnmanagedType.LPWStr)] StringBuilder s, int cch);
        void SetDescription([MarshalAs(UnmanagedType.LPWStr)] string s);
        void GetWorkingDirectory([Out, MarshalAs(UnmanagedType.LPWStr)] StringBuilder s, int cch);
        void SetWorkingDirectory([MarshalAs(UnmanagedType.LPWStr)] string s);
        void GetArguments([Out, MarshalAs(UnmanagedType.LPWStr)] StringBuilder s, int cch);
        void SetArguments([MarshalAs(UnmanagedType.LPWStr)] string s);
        void GetHotkey(out short k);
        void SetHotkey(short k);
        void GetShowCmd(out int c);
        void SetShowCmd(int c);
        void GetIconLocation([Out, MarshalAs(UnmanagedType.LPWStr)] StringBuilder s, int cch, out int i);
        void SetIconLocation([MarshalAs(UnmanagedType.LPWStr)] string s, int i);
        void SetRelativePath([MarshalAs(UnmanagedType.LPWStr)] string s, int r);
        void Resolve(IntPtr hwnd, int flags);
        void SetPath([MarshalAs(UnmanagedType.LPWStr)] string s);
    }

    [StructLayout(LayoutKind.Sequential, Pack = 4)]
    struct PROPERTYKEY { public Guid fmtid; public uint pid; }

    [StructLayout(LayoutKind.Explicit, Size = 16)]
    struct PROPVARIANT { [FieldOffset(0)] public ushort vt; [FieldOffset(8)] public IntPtr p; }

    [ComImport, Guid("886D8EEB-8CF2-4446-8D02-CDBA1DBDCF99"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface IPropertyStore
    {
        void GetCount(out uint c);
        void GetAt(uint i, out PROPERTYKEY k);
        void GetValue(ref PROPERTYKEY k, out PROPVARIANT v);
        void SetValue(ref PROPERTYKEY k, ref PROPVARIANT v);
        void Commit();
    }

    [ComImport, Guid("00021401-0000-0000-C000-000000000046")]
    class ShellLink { }

    public static void Create(string lnk, string target, string workDir, string icon, string desc, string appId)
    {
        var link = (IShellLinkW)new ShellLink();
        link.SetPath(target);
        link.SetWorkingDirectory(workDir);
        link.SetIconLocation(icon, 0);
        link.SetDescription(desc);

        // System.AppUserModel.ID
        var key = new PROPERTYKEY { fmtid = new Guid("9F4C2855-9F79-4B39-A8D0-E1D42DE1D5F3"), pid = 5 };
        var val = new PROPVARIANT { vt = 31 /* VT_LPWSTR */, p = Marshal.StringToCoTaskMemUni(appId) };
        var store = (IPropertyStore)link;
        store.SetValue(ref key, ref val);
        store.Commit();
        Marshal.FreeCoTaskMem(val.p);

        ((IPersistFile)link).Save(lnk, true);
    }
}
"@

if (-not (Test-Path $exe)) { throw "$exeName not found in $dir" }

if (-not $StartMenuDir) { $StartMenuDir = [Environment]::GetFolderPath("Programs") }
$startMenu = Join-Path $StartMenuDir "$Name.lnk"
foreach ($lnk in @((Join-Path $dir "$Name.lnk"), $startMenu)) {
    [AppIdShortcut]::Create($lnk, $exe, $dir, $icon, "$Name voice assistant", $appId)
    Write-Host "Created $lnk"
}

